#!/usr/bin/env python3
"""校验「关键常量」与版本号是否与代码一致。

背景（外部评审 M-4 / M-5）：测试计数、TTL、2GB 上限、文件名上限、版本号这类事实
同时写在 README、地图、PRIVACY、决策里，过去没有任何机械门禁，改代码后文档会静默漂移。
现在的约定是：**数值只在 `docs/milestones.md` 的「关键常量」表里维护一份**，
本脚本把它与代码常量 / 构建配置对照；README 等文档只复述，脚本同时抽查复述是否还在。

用法：
    python3 tools/facts_check.py

退出码 0 = 一致；1 = 有漂移（会打印每一处不一致）。
纯标准库，可在 QA / 本地直接跑。
"""

from __future__ import annotations

import ast
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent

FACTS_SECTION = "## 关键常量（唯一来源）"


def read(rel: str) -> str:
    return (ROOT / rel).read_text(encoding="utf-8")


def eval_int_expr(expr: str) -> int:
    """只接受数字与 `+ - * /` 的常量表达式，避免 eval 出安全问题。"""
    # Kotlin 的 Long 字面量后缀（10L / 2L）不是合法 Python：先去掉所有数字后的 L
    expr = re.sub(r"(?<=\d)[Ll]\b", "", expr.strip())
    node = ast.parse(expr, mode="eval")

    def walk(n: ast.AST) -> int:
        if isinstance(n, ast.Expression):
            return walk(n.body)
        if isinstance(n, ast.Constant) and isinstance(n.value, (int, float)):
            return int(n.value)
        if isinstance(n, ast.BinOp):
            left, right = walk(n.left), walk(n.right)
            if isinstance(n.op, ast.Mult):
                return left * right
            if isinstance(n.op, ast.Add):
                return left + right
            if isinstance(n.op, ast.Sub):
                return left - right
            if isinstance(n.op, ast.Div):
                return left // right
        raise ValueError(f"不支持的常量表达式: {expr!r}")

    return walk(node)


def const_int(rel: str, name: str) -> int:
    text = read(rel)
    hit = re.search(rf"const val {name}\s*(?::\s*Long)?\s*=\s*([0-9L*+\-/ ]+)", text)
    if not hit:
        raise SystemExit(f"找不到常量 {name}（{rel}）")
    return eval_int_expr(hit.group(1))


def format_ms(ms: int) -> str:
    if ms % 3_600_000 == 0:
        return f"{ms // 3_600_000} 小时"
    return f"{ms // 60_000} 分钟"


def format_gb(n: int) -> str:
    return f"{n // (1024 ** 3)} GB"


def parse_facts_table() -> dict[str, str]:
    text = read("docs/milestones.md")
    start = text.find(FACTS_SECTION)
    if start < 0:
        raise SystemExit(f"docs/milestones.md 缺少章节「{FACTS_SECTION}」")
    rest = text[start + len(FACTS_SECTION):]
    end = rest.find("\n## ")
    section = rest if end < 0 else rest[:end]
    facts: dict[str, str] = {}
    for line in section.splitlines():
        line = line.strip()
        if not line.startswith("|") or line.startswith("| ---"):
            continue
        cells = [cell.strip() for cell in line.strip("|").split("|")]
        if len(cells) < 2 or cells[0] == "事实":
            continue
        facts[cells[0]] = cells[1]
    if not facts:
        raise SystemExit("「关键常量」表解析为空")
    return facts


def main() -> int:
    facts = parse_facts_table()
    errors: list[str] = []

    def expect(key: str, actual: str) -> None:
        if key not in facts:
            errors.append(f"表中缺少事实：{key}")
            return
        if facts[key] != actual:
            errors.append(f"{key}: 表里是「{facts[key]}」，代码是「{actual}」")

    # ---- 代码常量 vs 表 ----
    expect("未交付缓存 TTL", format_ms(const_int("app/src/main/java/moe/hellorename/CacheCleaner.kt", "UNDELIVERED_TTL_MS")))
    expect("已交付缓存 TTL", format_ms(const_int("app/src/main/java/moe/hellorename/CacheCleaner.kt", "DELIVERED_TTL_MS")))
    expect("后台宽限（离开界面后多久开始算未交付）", format_ms(const_int("app/src/main/java/moe/hellorename/MainActivity.kt", "BACKGROUND_GRACE_MS")))
    expect("未知大小流复制上限", format_gb(const_int("app/src/main/java/moe/hellorename/CacheCleaner.kt", "MAX_UNKNOWN_STREAM_BYTES")))
    expect("文件名 UTF-8 上限", f"{const_int('app/src/main/java/moe/hellorename/FileNameUtils.kt', 'MAX_NAME_BYTES')} B")
    expect("扩展名长度上限", f"{const_int('app/src/main/java/moe/hellorename/FileNameUtils.kt', 'MAX_EXT_LENGTH')} 字符")

    dimens = read("app/src/main/res/values/dimens.xml")
    top_bar = re.search(r'<dimen name="top_bar_height">(\d+)dp</dimen>', dimens)
    if not top_bar:
        errors.append("找不到 top_bar_height 尺寸")
    else:
        expect("顶栏高度", f"{top_bar.group(1)}dp")

    # ---- 版本号：默认值 / floor / CHANGELOG 顶部 ----
    gradle = read("app/build.gradle.kts")
    version_name = re.search(r'\?: "([0-9]+\.[0-9]+\.[0-9]+)"', gradle)
    version_code = re.search(r"\?: (\d+)", gradle)
    if not version_name or not version_code:
        errors.append("app/build.gradle.kts 里找不到版本默认值")
    else:
        expect("versionName", version_name.group(1))
        expect("versionCode", version_code.group(1))

    build_yml = read(".github/workflows/build.yml")
    floor = re.search(r'if \[ "\$CODE" -lt (\d+) \]; then CODE=\1; fi', build_yml)
    if not floor:
        errors.append("build.yml 里找不到 versionCode floor")
    elif "versionCode" in facts and facts["versionCode"] != floor.group(1):
        errors.append(f"build.yml floor 是 {floor.group(1)}，表里 versionCode 是 {facts['versionCode']}")

    changelog_top = re.search(r"^## \[([0-9]+\.[0-9]+\.[0-9]+)\]", read("CHANGELOG.md"), re.MULTILINE)
    if not changelog_top:
        errors.append("CHANGELOG.md 顶部没有 `## [x.y.z]`")
    elif "versionName" in facts and facts["versionName"] != changelog_top.group(1):
        errors.append(f"CHANGELOG 顶部是 {changelog_top.group(1)}，表里 versionName 是 {facts['versionName']}")

    # ---- 文档复述抽查：数值只维护在表里，但 README/地图/PRIVACY 仍在复述，抽查它们还一致 ----
    restated: list[tuple[str, str, list[str]]] = [
        ("10 分钟", "未交付缓存 TTL", ["README.md", "PRIVACY.md", ".agents/maps/app/cache.md"]),
        ("24 小时", "已交付缓存 TTL", ["README.md", "PRIVACY.md", ".agents/maps/app/cache.md"]),
        ("30 分钟", "后台宽限（离开界面后多久开始算未交付）", ["README.md", "PRIVACY.md", ".agents/maps/app/cache.md", ".agents/maps/app/entry.md"]),
        ("2GB|2 GB", "未知大小流复制上限", ["README.md", ".agents/maps/app/cache.md", ".agents/maps/app/share-io.md"]),
        ("240", "文件名 UTF-8 上限", ["README.md", ".agents/maps/app/naming.md"]),
        ("56dp", "顶栏高度", ["README.md", ".agents/maps/app/ui.md"]),
    ]
    for pattern, key, files in restated:
        if key in facts and facts[key] == "":
            continue
        for rel in files:
            if not re.search(pattern, read(rel)):
                errors.append(f"{rel} 没有复述「{key}」（找不到 /{pattern}/）")

    if errors:
        print("facts_check.py 失败：关键常量/版本号与代码不一致", file=sys.stderr)
        for error in errors:
            print(f"  - {error}", file=sys.stderr)
        return 1
    print(f"PASS: {len(facts)} 条关键常量与版本号一致，文档复述抽查通过")
    return 0


if __name__ == "__main__":
    sys.exit(main())
