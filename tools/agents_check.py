#!/usr/bin/env python3
"""知识层结构自检：模块注册表 / 模块地图 / 决策快照 / 技能文件。

目标：让「AI 读的索引」可被机械检查，避免出现死链、超限地图、行号引用漂移。
只依赖标准库；不访问网络、不读构建产物。

用法：
    python3 tools/agents_check.py [--summary-file PATH] [--max-bytes N]

退出码：有 error 时为 1；只有 warning 时为 0。
"""

from __future__ import annotations

import argparse
import re
import sys
from dataclasses import dataclass, field
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MAPS = ROOT / ".agents" / "maps"
DECISIONS = ROOT / ".agents" / "decisions"
SKILLS = ROOT / ".agents" / "skills"
MODULES_FILE = ROOT / ".agents" / "MODULES.md"

MAP_MAX_BYTES = 8192
DECISION_MAX_BYTES = 8192
MODULES_MAX_BYTES = 16384

MAP_HEADINGS = [
    "职责",
    "入口与关键类型",
    "数据流 / 生命周期",
    "依赖（入向 / 出向）",
    "不变量与坑",
    "已知问题 / 技术债",
    "待验证",
]
MAP_SUBHEADINGS = ["入向", "出向"]
REQUIRED_SKILLS = ["commit-context", "map-module", "distill-module", "fable-mind"]
REQUIRED_DOCS = [
    "docs/design.md",
    "docs/milestones.md",
    "docs/tooling.md",
    "docs/release.md",
    "docs/rounds/README.md",
]

MODULE_RE = re.compile(r"^-\s+`([a-z0-9][a-z0-9/-]*)`\s+—\s+(.+)$")
VERIFIED_RE = re.compile(r"^> Verified: \d{4}-\d{2}-\d{2}", re.MULTILINE)
# 决策文件头固定为 `> Last distilled: YYYY-MM-DD（HEAD = <短 sha>）`
DISTILLED_RE = re.compile(
    r"^> Last distilled: \d{4}-\d{2}-\d{2}[（(]HEAD = [0-9a-f]{7,40}[）)]", re.MULTILINE
)
TITLE_RE = re.compile(r"^# .+（([a-z0-9][a-z0-9/-]*)）Map\s*$", re.MULTILINE)
DECISION_TITLE_RE = re.compile(r"^# .+（([a-z0-9][a-z0-9/-]*)）Decisions\s*$", re.MULTILINE)
# 任何 path:line 引用（本仓库的代码/脚本/配置/文档扩展名）
PATH_LINE_RE = re.compile(
    r"(?<![\w/.-])[\w./-]+\.(?:kt|kts|java|py|sh|xml|yml|yaml|gradle|md|properties):\d+\b"
)


@dataclass
class Report:
    errors: list[str] = field(default_factory=list)
    warnings: list[str] = field(default_factory=list)
    checked: int = 0

    def error(self, message: str) -> None:
        self.errors.append(message)

    def warn(self, message: str) -> None:
        self.warnings.append(message)


def read_text(path: Path) -> str:
    return path.read_text(encoding="utf-8")


def size_of(path: Path) -> int:
    return path.stat().st_size


def parse_modules(report: Report) -> list[tuple[str, str, str]]:
    """返回 [(id, section, description)]。"""
    if not MODULES_FILE.is_file():
        report.error(f"缺少模块注册表: {MODULES_FILE.relative_to(ROOT)}")
        return []
    text = read_text(MODULES_FILE)
    if len(text.encode("utf-8")) > MODULES_MAX_BYTES:
        report.error(
            f"MODULES.md 超过 {MODULES_MAX_BYTES} B 预算（当前 {size_of(MODULES_FILE)} B），应精简条目"
        )
    entries: list[tuple[str, str, str]] = []
    seen: set[str] = set()
    section = ""
    for raw in text.splitlines():
        line = raw.rstrip()
        if line.startswith("## "):
            section = line[3:].strip()
            continue
        match = MODULE_RE.match(line)
        if not match:
            continue
        module_id, description = match.group(1), match.group(2).strip()
        if module_id in seen:
            report.error(f"MODULES.md 里模块 ID 重复: {module_id}")
            continue
        seen.add(module_id)
        if not description:
            report.error(f"MODULES.md 模块 {module_id} 缺少一句职责描述")
        entries.append((module_id, section, description))
    return entries


def module_path(module_id: str, base: Path) -> Path:
    return base / f"{module_id}.md"


def check_map(module_id: str, report: Report, max_bytes: int, warn_bytes: int) -> None:
    path = module_path(module_id, MAPS)
    rel = path.relative_to(ROOT).as_posix()
    if not path.is_file():
        report.error(f"模块 {module_id} 没有地图: {rel}（先跑 map-module）")
        return
    size = size_of(path)
    if size > max_bytes:
        report.error(f"{rel} 超过 {max_bytes} B 上限（当前 {size} B），拆分模块或精简")
    elif size > warn_bytes:
        report.warn(f"{rel} 已用 {size}/{max_bytes} B 预算（>80%），考虑压缩或拆分")
    text = read_text(path)
    lines = text.splitlines()
    first_line = next((line.strip() for line in lines if line.strip()), "")
    title = TITLE_RE.match(first_line)
    if not title:
        report.error(f"{rel} 第一行应为 `# <中文名>（{module_id}）Map`")
    elif title.group(1) != module_id:
        report.error(f"{rel} 标题里的模块 ID 与注册表不一致: {title.group(1)} != {module_id}")
    if not VERIFIED_RE.search(text):
        report.error(f"{rel} 缺少 `> Verified: YYYY-MM-DD（…）` 行")
    decision_ref = f".agents/decisions/{module_id}.md"
    if decision_ref not in text:
        report.warn(f"{rel} 引言里没有指向 `{decision_ref}`")
    elif not module_path(module_id, DECISIONS).is_file():
        report.warn(f"{rel} 指向的 `{decision_ref}` 不存在（决策可选，但链接不应悬空）")

    h2_lines: list[tuple[int, str]] = [
        (index, line[3:].strip())
        for index, line in enumerate(lines)
        if line.startswith("## ")
    ]
    heading_positions: dict[str, int] = {}
    for index, name in h2_lines:
        if name in heading_positions:
            report.warn(f"{rel} 二级标题 `## {name}` 重复")
        heading_positions.setdefault(name, index)
    for heading in MAP_HEADINGS:
        if heading not in heading_positions:
            report.error(f"{rel} 缺少二级标题 `## {heading}`")
    if all(heading in heading_positions for heading in MAP_HEADINGS):
        ordered = sorted(MAP_HEADINGS, key=lambda heading: heading_positions[heading])
        if ordered != MAP_HEADINGS:
            report.error(f"{rel} 章节顺序与模板不一致: {' / '.join(ordered)}")

    dep = "依赖（入向 / 出向）"
    if dep in heading_positions:
        start = heading_positions[dep]
        end = next((index for index, _name in h2_lines if index > start), len(lines))
        subheadings = {line[4:].strip() for line in lines[start + 1 : end] if line.startswith("### ")}
        for sub in MAP_SUBHEADINGS:
            if sub not in subheadings:
                report.error(f"{rel} 的「依赖」一节缺少 `### {sub}`")

    hit = PATH_LINE_RE.search(text)
    if hit:
        report.error(f"{rel} 含行号引用（会漂移，改成函数/文件名描述）: {hit.group(0)}")


def check_decision(module_id: str, report: Report) -> None:
    path = module_path(module_id, DECISIONS)
    if not path.is_file():
        return  # 决策文件可选（不是每个模块都有值得蒸馏的决策）
    rel = path.relative_to(ROOT).as_posix()
    size = size_of(path)
    if size > DECISION_MAX_BYTES:
        report.warn(f"{rel} 超过 {DECISION_MAX_BYTES} B，考虑压缩或拆分")
    text = read_text(path)
    first_line = next((line.strip() for line in text.splitlines() if line.strip()), "")
    title = DECISION_TITLE_RE.match(first_line)
    if not title:
        report.error(f"{rel} 第一行应为 `# <中文名>（{module_id}）Decisions`")
    elif title.group(1) != module_id:
        report.error(f"{rel} 标题里的模块 ID 与注册表不一致: {title.group(1)}")
    if not DISTILLED_RE.search(text):
        report.error(f"{rel} 缺少 `> Last distilled: YYYY-MM-DD（HEAD = <sha>）` 行")


def check_skills(report: Report) -> None:
    for name in REQUIRED_SKILLS:
        path = SKILLS / name / "SKILL.md"
        rel = path.relative_to(ROOT).as_posix()
        if not path.is_file():
            report.error(f"缺少技能文件: {rel}")
            continue
        text = read_text(path)
        if not text.startswith("---"):
            report.error(f"{rel} 缺少 YAML frontmatter")
            continue
        front = text.split("---", 2)[1]
        if f"name: {name}" not in front:
            report.error(f"{rel} 的 frontmatter name 应为 `{name}`")
        if "description:" not in front:
            report.error(f"{rel} 的 frontmatter 缺少 description")


def check_docs(report: Report) -> None:
    for rel in REQUIRED_DOCS:
        if not (ROOT / rel).is_file():
            report.error(f"缺少文档: {rel}")
    agents = ROOT / "AGENTS.md"
    if not agents.is_file():
        report.error("缺少 AGENTS.md")
        return
    text = read_text(agents)
    for token in (".agents/MODULES.md", ".agents/skills/", "docs/release.md"):
        if token not in text:
            report.warn(f"AGENTS.md 没有提到 {token}（知识闭环入口可能不完整）")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--summary-file", help="把结果追加到该文件（GitHub Step Summary）")
    parser.add_argument("--max-bytes", type=int, default=MAP_MAX_BYTES, help="单张地图字节上限")
    args = parser.parse_args()

    report = Report()
    entries = parse_modules(report)
    report.checked = len(entries)

    if entries:
        count = len(entries)
        if count < 10:
            report.warn(f"模块注册表只有 {count} 条，建议 10–25 条（太少说明切分不够细）")
        elif count > 25:
            report.warn(f"模块注册表有 {count} 条，建议 10–25 条（太多说明切分过细）")
        warn_bytes = int(args.max_bytes * 0.8)
        for module_id, _section, _description in entries:
            check_map(module_id, report, args.max_bytes, warn_bytes)
            check_decision(module_id, report)
        registered = {module_id for module_id, _s, _d in entries}
        for directory in (MAPS, DECISIONS):
            if not directory.is_dir():
                continue
            for path in sorted(directory.rglob("*.md")):
                module_id = path.relative_to(directory).with_suffix("").as_posix()
                if module_id not in registered:
                    report.error(
                        f"{path.relative_to(ROOT).as_posix()} 对应的模块 {module_id} "
                        "不在 MODULES.md 里（先注册，或删掉孤儿文件）"
                    )

    check_skills(report)
    check_docs(report)

    lines: list[str] = []
    if report.errors:
        lines.append(f"FAIL: {len(report.errors)} 个错误（检查了 {report.checked} 个模块）")
    else:
        lines.append(f"PASS: {report.checked} 个模块的结构自检通过")
    for message in report.errors:
        lines.append(f"  ERROR {message}")
    for message in report.warnings:
        lines.append(f"  WARN  {message}")

    output = "\n".join(lines)
    print(output)
    if args.summary_file:
        with open(args.summary_file, "a", encoding="utf-8") as handle:
            handle.write("\n### 知识层结构自检\n\n```\n" + output + "\n```\n")
    return 1 if report.errors else 0


if __name__ == "__main__":
    sys.exit(main())
