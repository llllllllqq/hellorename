#!/usr/bin/env python3
"""测试计数门禁：实际跑出的条数必须与 `docs/milestones.md` 的「当前测试计数」一致。

背景（外部评审 M-12 / M-4）：测试条数（JVM 90 / instrumentation 24）同时写在 README、
AGENTS、design、MODULES、地图等多处，但 CI 只跑测试、不核对条数——删测试或测试被跳过
时所有文档仍写着旧数字，门禁全绿。本脚本做两件事：

1. 从 `docs/milestones.md` 的「当前测试计数」表解析期望值；
2. 从 Gradle 的 JUnit XML（`test-results/testDebugUnitTest/TEST-*.xml`）或
   instrumentation XML（`androidTest-results/connected/**/*.xml`）求和实际条数，
   不一致即 exit 1；
3. 抽查其它文档里重复出现的计数（宽松匹配 `**90**`、`90 条 JVM`、`JVM（90 条）` 等
   常见写法）：匹配到的必须等于期望值，匹配不到就 SKIP（不因写法不同而误拦）。

用法：
    # QA：单测跑完后
    python3 tools/count_check.py --junit app/build/test-results/testDebugUnitTest
    # emulator-ui：connectedDebugAndroidTest 跑完后
    python3 tools/count_check.py --android app/build/outputs/androidTest-results/connected

只依赖标准库；不跑 Gradle、不联网。
退出码：0 = 一致；1 = 计数不一致 / 报告缺失；2 = 期望表解析失败。
"""

from __future__ import annotations

import argparse
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MILESTONES = ROOT / "docs" / "milestones.md"

COUNT_TABLE_HEADING = "## 当前测试计数"
# 「已验证的发布事实」是历史记录（某次 run 的条数），不是「当前计数」，
# 用它做门禁会在测试数变化后误报；所以只核对它之前的部分。
HISTORY_HEADING = "## 已验证的发布事实"

# 这些文件里重复复述了测试计数（M-4 的 8 处），抽查它们是否跟期望值一致。
CHECK_FILES = [
    "README.md",
    "AGENTS.md",
    "docs/design.md",
    "docs/milestones.md",
    ".agents/MODULES.md",
    ".agents/maps/test/jvm.md",
    ".agents/maps/test/instrumentation.md",
]
# 地图测试文件本身只说「共 N 条」，没有类型关键词，用文件默认类型。
DEFAULT_TYPE = {
    ".agents/maps/test/jvm.md": "jvm",
    ".agents/maps/test/instrumentation.md": "instr",
}

JVM_KEYWORDS = re.compile(r"JVM|单元测试|单测")
INSTR_KEYWORDS = re.compile(r"instrumentation|仪器测试|androidTest")
# 宽松的「计数写法」：`**90**`（加粗）或 `90 条`（但要排除「10 条断言」这种断言数）；
# `90/24 条` 单独成对解析。
BOLD_RE = re.compile(r"\*\*(\d+)\*\*")
COND_RE = re.compile(r"(?<![\d.])(\d+)\s*条(?!\s*断言)")
PAIR_RE = re.compile(r"(?<![\d.])(\d+)\s*/\s*(\d+)\s*条(?!\s*断言)")


class CountError(Exception):
    """期望表解析失败（配置问题，用退出码 2 与「计数不一致」区分）。"""


def read_text(path: Path) -> str:
    return path.read_text(encoding="utf-8")


def parse_count_cell(cell: str) -> int | None:
    match = re.fullmatch(r"\*{0,2}(\d+)\*{0,2}", cell.strip())
    return int(match.group(1)) if match else None


def parse_expected(text: str) -> dict[str, int]:
    """从「当前测试计数」表解析 JVM / instrumentation 期望条数。"""
    start = text.find(COUNT_TABLE_HEADING)
    if start < 0:
        raise CountError(f"docs/milestones.md 缺少章节「{COUNT_TABLE_HEADING}」")
    rest = text[start + len(COUNT_TABLE_HEADING):]
    end = rest.find("\n## ")
    section = rest if end < 0 else rest[:end]
    expected: dict[str, int] = {}
    for line in section.splitlines():
        line = line.strip()
        if not line.startswith("|"):
            continue
        cells = [cell.strip() for cell in line.strip("|").split("|")]
        if len(cells) < 2:
            continue
        name, cell = cells[0], cells[1]
        number = parse_count_cell(cell)
        if number is None:
            continue
        if "JVM" in name:
            expected["jvm"] = number
        elif "instrumentation" in name.lower():
            expected["instr"] = number
    missing = [key for key in ("jvm", "instr") if key not in expected]
    if missing:
        raise CountError(
            "「当前测试计数」表解析不完整，缺少: " + ", ".join(missing)
        )
    return expected


def xml_test_count(path: Path) -> int:
    """单个报告文件的测试条数：优先取根 testsuites/testsuite 的 tests 属性。"""
    root = ET.parse(path).getroot()
    if root.tag == "testsuites":
        declared = root.get("tests")
        if declared is not None and declared.isdigit():
            return int(declared)
        return sum(int(suite.get("tests", "0")) for suite in root.iter("testsuite"))
    if root.tag == "testsuite":
        return int(root.get("tests", "0"))
    raise ValueError(f"根元素不是 testsuite/testsuites（是 {root.tag}）")


def report_files(path: Path, pattern: str) -> list[Path]:
    if path.is_file():
        return [path]
    if path.is_dir():
        return sorted(path.rglob(pattern))
    return []


def sum_reports(path: Path, pattern: str, label: str) -> tuple[int, list[tuple[Path, int]]]:
    files = report_files(path, pattern)
    if not files:
        raise CountError(
            f"没找到 {label} 的测试结果 XML（路径 {path.as_posix()}，匹配 {pattern}）："
            "测试可能没跑、被跳过，或报告路径变了；计数门禁拒绝在无报告时放行"
        )
    total = 0
    parsed: list[tuple[Path, int]] = []
    for file_path in files:
        try:
            count = xml_test_count(file_path)
        except (ET.ParseError, ValueError) as exc:
            raise CountError(f"解析测试报告失败: {file_path.as_posix()}: {exc}") from exc
        total += count
        parsed.append((file_path, count))
    return total, parsed


def keyword_positions(line: str) -> tuple[list[int], list[int]]:
    jvm = [match.start() for match in JVM_KEYWORDS.finditer(line)]
    instr = [match.start() for match in INSTR_KEYWORDS.finditer(line)]
    return jvm, instr


def classify_count(
    pos: int,
    jvm_positions: list[int],
    instr_positions: list[int],
    default_type: str | None,
) -> str | None:
    """把行内数字归到 jvm / instr：就近取类型关键词，没有关键词才用文件默认类型。"""
    if jvm_positions and instr_positions:
        candidates: list[tuple[int, int, str]] = []
        for keyword_pos in jvm_positions:
            candidates.append((abs(pos - keyword_pos), 0 if keyword_pos <= pos else 1, "jvm"))
        for keyword_pos in instr_positions:
            candidates.append((abs(pos - keyword_pos), 0 if keyword_pos <= pos else 1, "instr"))
        candidates.sort()
        return candidates[0][2]
    if jvm_positions:
        return "jvm"
    if instr_positions:
        return "instr"
    return default_type


def counts_in_line(line: str, default_type: str | None) -> dict[str, set[int]]:
    found: dict[str, set[int]] = {"jvm": set(), "instr": set()}
    jvm_positions, instr_positions = keyword_positions(line)
    pair_spans: list[tuple[int, int]] = []
    # `90/24 条`：本仓库惯例是 JVM / instrumentation 一对，直接按位置拆开。
    for match in PAIR_RE.finditer(line):
        found["jvm"].add(int(match.group(1)))
        found["instr"].add(int(match.group(2)))
        pair_spans.append((match.start(), match.end()))

    def inside_pair(position: int) -> bool:
        return any(start <= position < end for start, end in pair_spans)

    # 加粗数字：`**90**`；同行有类型关键词就按就近归类，否则归文件默认类型。
    for match in BOLD_RE.finditer(line):
        position = match.start(1)
        if inside_pair(position):
            continue
        kind = classify_count(position, jvm_positions, instr_positions, default_type)
        if kind:
            found[kind].add(int(match.group(1)))

    # `N 条`：排除「N 条断言」这类非测试计数。
    for match in COND_RE.finditer(line):
        position = match.start(1)
        if inside_pair(position):
            continue
        if jvm_positions or instr_positions:
            kind = classify_count(position, jvm_positions, instr_positions, default_type)
        elif default_type and (
            re.search(r"共\s*$", line[:position]) or re.search(r"[（(]\s*$", line[:position])
        ):
            # 地图里没有类型关键词的「共 N 条」「（N 条）」才是总数；
            # 类级用例数（如「xxxTest 34 条」）没有这两个引导词，不误算。
            kind = default_type
        else:
            kind = None
        if kind:
            found[kind].add(int(match.group(1)))
    return found


def check_docs(expected: dict[str, int]) -> tuple[list[str], list[str], list[str]]:
    """返回 (errors, oks, skips)。匹配不到计数写法的文件只 SKIP，不失败。"""
    errors: list[str] = []
    oks: list[str] = []
    skips: list[str] = []
    labels = {"jvm": "JVM 单元测试", "instr": "instrumentation"}
    for rel in CHECK_FILES:
        path = ROOT / rel
        if not path.is_file():
            errors.append(f"缺少要抽查计数的文档: {rel}")
            continue
        text = read_text(path)
        if rel == "docs/milestones.md" and HISTORY_HEADING in text:
            text = text.split(HISTORY_HEADING, 1)[0]
        found: dict[str, list[tuple[int, int]]] = {"jvm": [], "instr": []}
        for lineno, line in enumerate(text.splitlines(), 1):
            for kind, values in counts_in_line(line, DEFAULT_TYPE.get(rel)).items():
                found[kind].extend((value, lineno) for value in values)
        for kind in ("jvm", "instr"):
            label = labels[kind]
            if not found[kind]:
                skips.append(f"{rel}: {label} 未匹配到计数写法（SKIP）")
                continue
            mismatches = [(value, lineno) for value, lineno in found[kind] if value != expected[kind]]
            if mismatches:
                for value, lineno in mismatches:
                    errors.append(
                        f"{rel}:{lineno} 的 {label} 计数是 {value}，"
                        f"期望 {expected[kind]}（与期望计数表不一致）"
                    )
            else:
                oks.append(f"{rel}: {label} = {expected[kind]}（{len(found[kind])} 处）")
    return errors, oks, skips


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--junit", help="JVM 单测结果目录（test-results/testDebugUnitTest）")
    parser.add_argument("--android", help="instrumentation 结果目录（androidTest-results/connected）")
    parser.add_argument("--milestones", default=str(MILESTONES), help="期望值来源（默认 docs/milestones.md）")
    parser.add_argument("--summary-file", help="把结果追加到该文件（GitHub Step Summary）")
    args = parser.parse_args()

    try:
        expected = parse_expected(read_text(Path(args.milestones)))
    except (OSError, CountError) as exc:
        print(f"FAIL: 读取期望计数失败: {exc}")
        return 2

    errors: list[str] = []
    lines = [
        "",
        "=" * 72,
        "测试计数核对",
        "=" * 72,
        f"期望（{args.milestones}）: JVM 单元测试={expected['jvm']} / "
        f"instrumentation={expected['instr']}",
    ]

    if args.junit:
        try:
            total, parsed = sum_reports(Path(args.junit), "TEST-*.xml", "JVM 单测")
        except CountError as exc:
            errors.append(str(exc))
        else:
            detail = ", ".join(f"{file_path.name}={count}" for file_path, count in parsed)
            lines.append(f"JVM 实际: {total}（{len(parsed)} 个 XML: {detail}）")
            if total != expected["jvm"]:
                errors.append(
                    f"JVM 单测实际 {total} 条，期望 {expected['jvm']} 条"
                    "（删测试或测试被跳过？同步 docs/milestones.md 与 README）"
                )
            else:
                lines.append(f"✅ JVM 单测条数一致（{total}）")
    else:
        lines.append("SKIP: 没给 --junit，跳过 JVM 实际条数核对")

    if args.android:
        try:
            total, parsed = sum_reports(Path(args.android), "*.xml", "instrumentation")
        except CountError as exc:
            errors.append(str(exc))
        else:
            detail = ", ".join(f"{file_path.name}={count}" for file_path, count in parsed)
            lines.append(f"instrumentation 实际: {total}（{len(parsed)} 个 XML: {detail}）")
            if total != expected["instr"]:
                errors.append(
                    f"instrumentation 实际 {total} 条，期望 {expected['instr']} 条"
                    "（删测试或测试被跳过？同步 docs/milestones.md 与地图）"
                )
            else:
                lines.append(f"✅ instrumentation 条数一致（{total}）")
    else:
        lines.append("SKIP: 没给 --android，跳过 instrumentation 实际条数核对")

    doc_errors, doc_oks, doc_skips = check_docs(expected)
    errors.extend(doc_errors)
    lines.append("-" * 72)
    lines.append(f"文档复述抽查: {len(doc_oks)} 处一致 / {len(doc_skips)} 处 SKIP / "
                 f"{len(doc_errors)} 处不一致")
    lines.extend(f"  OK   {item}" for item in doc_oks)
    lines.extend(f"  SKIP {item}" for item in doc_skips)
    lines.extend(f"  FAIL {item}" for item in doc_errors)

    lines.append("-" * 72)
    if errors:
        lines.append(f"❌ 计数门禁不通过：{len(errors)} 个问题")
        for error in errors:
            lines.append(f"  - {error}")
    else:
        lines.append("✅ 计数门禁通过")
    lines.append("=" * 72)
    output = "\n".join(lines)
    print(output)

    if args.summary_file:
        try:
            with open(args.summary_file, "a", encoding="utf-8") as handle:
                handle.write("\n### 测试计数核对\n\n```\n" + output + "\n```\n")
        except OSError as exc:
            print(f"写入 summary 失败: {exc}")

    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
