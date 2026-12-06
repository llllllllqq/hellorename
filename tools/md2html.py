#!/usr/bin/env python3
"""
把仓库里的 Markdown 文档转成“关于”页用的自包含 HTML。

构建时由 `app/build.gradle.kts` 的 `generateReadmeHtml` 任务调用：

    python3 tools/md2html.py \
        --readme README.md --license LICENSE \
        --notices THIRD_PARTY_NOTICES.md --privacy PRIVACY.md \
        --out app/build/generated/readme/readme.html

设计约束：

* **零第三方依赖**，只用标准库（CI 与本机都有 python3）；
* 只实现仓库里实际用到的 Markdown 子集：标题、段落、粗体、行内代码、链接、
  引用、有序/无序列表、围栏代码块、表格、分隔线。不做通用 Markdown 实现；
* 不做网络请求、不加图片：README 里的徽章是 shields.io 远程图片，应用没有
  INTERNET 权限，打包进去只会变成碎图标，转换时整条丢掉；
* 输出是**构建期快照**：tag 构建时它天然对应那个 tag 提交里的 README。

转换完会自检（标题数、代码块数、表格行数必须与源文件一致，输出里不得出现
`<img>` / `<script>`，链接 scheme 必须在白名单内），对不上就以非 0 退出，让构建失败——宁可不出包，也不
出一份悄悄丢内容的 README。
"""

from __future__ import annotations

import argparse
import html
import re
import sys
from pathlib import Path

# 运行时会被 Android 侧替换成主题色；未替换时浏览器用默认色，页面仍然可读。
THEME_TOKENS = ("{{THEME}}", "{{BG}}", "{{FG}}", "{{MUTED}}", "{{LINK}}", "{{CODE_BG}}", "{{BORDER}}")

# 仓库地址：README 里指向其它文件的相对链接在关于页里没有意义，
# 能页内跳的转锚点，其余转成 GitHub 上的绝对地址（点开需要联网）。
REPO = "https://github.com/llllllllqq/hellorename"
# 只允许这些显式 scheme；页内 #anchor 与仓库内相对路径另走分支。
LINK_SCHEMES = {"http", "https", "mailto", "tel"}
IN_PAGE_ANCHORS = {
    "LICENSE": "#license",
    "./LICENSE": "#license",
    "THIRD_PARTY_NOTICES.md": "#third-party",
    "PRIVACY.md": "#privacy",
}

TEMPLATE = """<!DOCTYPE html>
<html lang="zh-CN" data-theme="{{THEME}}">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>HelloRename README</title>
<style>
  :root { color-scheme: light; }
  :root[data-theme="dark"] { color-scheme: dark; }
  html { -webkit-text-size-adjust: 100%; }
  body {
    margin: 0;
    padding: 0 16px 40px;
    background: {{BG}};
    color: {{FG}};
    font-family: sans-serif;
    font-size: 15px;
    line-height: 1.65;
    word-wrap: break-word;
  }
  h1, h2, h3, h4 { line-height: 1.35; margin: 1.35em 0 .5em; font-weight: 600; }
  h2 { font-size: 1.25em; border-bottom: 1px solid {{BORDER}}; padding-bottom: .25em; }
  h3 { font-size: 1.1em; }
  h4 { font-size: 1em; }
  p { margin: .7em 0; }
  a { color: {{LINK}}; }
  code {
    font-family: monospace;
    font-size: .92em;
    background: {{CODE_BG}};
    border-radius: 4px;
    padding: 1px 4px;
  }
  pre {
    margin: .8em 0;
    padding: 12px;
    background: {{CODE_BG}};
    border-radius: 8px;
    white-space: pre-wrap;
    word-break: break-word;
    overflow-wrap: anywhere;
  }
  pre code { background: none; padding: 0; font-size: .88em; }
  blockquote {
    margin: 1em 0;
    padding: .1em 0 .1em 12px;
    border-left: 3px solid {{BORDER}};
    color: {{MUTED}};
  }
  table {
    width: 100%;
    margin: 1em 0;
    border-collapse: collapse;
    table-layout: fixed;
    font-size: 13px;
  }
  th, td {
    border: 1px solid {{BORDER}};
    padding: 6px 8px;
    vertical-align: top;
    text-align: left;
    word-break: break-word;
  }
  th { background: {{CODE_BG}}; font-weight: 600; }
  hr { border: 0; border-top: 1px solid {{BORDER}}; margin: 1.8em 0; }
  ul, ol { margin: .6em 0; padding-left: 1.4em; }
  li { margin: .35em 0; }
  li > ul, li > ol { margin: .35em 0; }
</style>
</head>
<body id="readme">
<main>
{{BODY}}
</main>
</body>
</html>
"""

# URL 里允许成对的圆括号（如 Wikipedia 的 Foo_(bar)）；只支持一层嵌套，够仓库用。
URL = r"((?:[^()\s]|\([^()\s]*\))+)"
CODE_SPAN = re.compile(r"`([^`]+)`")
BADGE = re.compile(r"\[!\[[^\]]*\]\(" + URL + r"\)\]\(" + URL + r"\)")
IMAGE = re.compile(r"!\[[^\]]*\]\(" + URL + r"\)")
LINK = re.compile(r"\[([^\]]+)\]\(" + URL + r"\)")
BOLD = re.compile(r"\*\*(.+?)\*\*")
HEADING = re.compile(r"^(#{1,6})\s+(.*?)\s*#*\s*$")
FENCE = re.compile(r"^\s*```")
LIST_ITEM = re.compile(r"^(\s*)([-*+]|\d+\.)\s+(.*)$")
HR = re.compile(r"^\s*[-*_]\s*[-*_]\s*[-*_][-*_\s]*$")
# GFM 分隔行里的单元格：:?-+:?（两侧冒号决定对齐），至少一个短横线。
DELIMITER_CELL = re.compile(r":?-+:?")


class Converter:
    """行内与块级转换；行内 token 表用于保护已生成的 HTML 片段。"""

    def __init__(self) -> None:
        self.tokens: list[str] = []
        self.stats = {"h2": 0, "pre": 0, "table_rows": 0}
        # 链接 scheme 等硬错误记在这里，由 main 汇总成构建失败；label/line 用于报出位置。
        self.errors: list[str] = []
        self.label = "<unknown>"
        self.line = 0

    def _fail(self, message: str) -> None:
        self.errors.append(f"{self.label}:{self.line}: {message}")

    # ---------------------------------------------------------------- 行内

    def _token(self, rendered: str) -> str:
        self.tokens.append(rendered)
        return f"\x00{len(self.tokens) - 1}\x00"

    def _restore(self, text: str) -> str:
        # token 内容里可能再嵌 token（链接文字里的行内代码），迭代到稳定为止
        for _ in range(6):
            restored = re.sub(r"\x00(\d+)\x00", lambda m: self.tokens[int(m.group(1))], text)
            if restored == text:
                break
            text = restored
        return text

    def inline(self, text: str) -> str:
        # 行内代码最先抽走：里面的 * [ ] < > 都是字面量
        text = CODE_SPAN.sub(lambda m: self._token("<code>" + html.escape(m.group(1)) + "</code>"), text)
        text = BADGE.sub("", text)   # [![徽章](图)](链接) 整条丢掉
        text = IMAGE.sub("", text)   # 其余远程图片也丢掉
        text = LINK.sub(lambda m: self._link(m.group(1), m.group(2)), text)
        text = html.escape(text)
        text = BOLD.sub(lambda m: "<strong>" + m.group(1) + "</strong>", text)
        return text

    def _link(self, label: str, href: str) -> str:
        href = href.strip()
        if href in IN_PAGE_ANCHORS:
            # 仓库内文档：转成页内锚点，离线也能点开
            href = IN_PAGE_ANCHORS[href]
        elif href.startswith("#"):
            pass  # 页内锚点原样保留
        else:
            scheme = re.match(r"^([a-zA-Z][a-zA-Z0-9+.-]*):", href)
            if scheme:
                # 只有明确无害的 scheme 才允许进 APK 资产；javascript:/data: 等直接判构建失败，
                # 不把链接写进产物（即使 WebView 现在关了 JS，也不给以后开门的机会）。
                if scheme.group(1).lower() not in LINK_SCHEMES:
                    self._fail(
                        f"链接 scheme 不在白名单（{scheme.group(1)}:）：{href}"
                    )
                    return self._token(self.inline(label))
            else:
                # 其它相对路径：转成 GitHub 上的绝对地址。
                # 只剥掉开头的 "./" 与前导 "/"，不能直接用 lstrip("./")——那会把
                # ".agents/xxx" 这类点目录的点一起吃掉，生成不存在的链接。
                relative = href
                while relative.startswith("./"):
                    relative = relative[2:]
                relative = relative.lstrip("/")
                href = REPO + "/blob/main/" + relative
        return self._token('<a href="' + html.escape(href) + '">' + self.inline(label) + "</a>")

    # ---------------------------------------------------------------- 块级

    def render(self, text: str, drop_first_h1: bool = False, label: str = "<unknown>") -> str:
        self.label = label
        lines = text.replace("\r\n", "\n").replace("\r", "\n").split("\n")
        out: list[str] = []
        i = 0
        seen_h1 = False

        def starts_block(index: int) -> bool:
            line = lines[index]
            if not line.strip():
                return True
            if FENCE.match(line) or HEADING.match(line) or line.lstrip().startswith(">"):
                return True
            if HR.match(line):
                return True
            if LIST_ITEM.match(line):
                return True
            if _is_table_start(lines, index):
                return True
            return False

        while i < len(lines):
            line = lines[i]
            if not line.strip():
                i += 1
                continue
            self.line = i + 1

            if FENCE.match(line):
                i += 1
                block: list[str] = []
                while i < len(lines) and not FENCE.match(lines[i]):
                    block.append(lines[i])
                    i += 1
                i += 1  # 跳过结束围栏
                out.append("<pre><code>" + html.escape("\n".join(block)) + "</code></pre>")
                self.stats["pre"] += 1
                continue

            match = HEADING.match(line)
            if match:
                level = len(match.group(1))
                text_in = match.group(2)
                if level == 1 and drop_first_h1 and not seen_h1:
                    seen_h1 = True
                    i += 1
                    continue
                if level == 2:
                    self.stats["h2"] += 1
                out.append(f"<h{level}>{self.inline(text_in)}</h{level}>")
                i += 1
                continue

            # 分隔线：--- / *** / ___（三个以上，且整行只有它）
            if re.match(r"^\s*[-*_]\s*[-*_]\s*[-*_][-*_\s]*$", line):
                out.append("<hr>")
                i += 1
                continue

            if line.lstrip().startswith(">"):
                quote: list[str] = []
                while i < len(lines) and lines[i].lstrip().startswith(">"):
                    quote.append(re.sub(r"^\s*>\s?", "", lines[i]))
                    i += 1
                out.append("<blockquote><p>" + self.inline(" ".join(quote)) + "</p></blockquote>")
                continue

            # 表格：表头行 + 分隔行（有/无前导竖线都认），与自检共用 _is_table_start
            if _is_table_start(lines, i):
                header = _split_row(lines[i])
                aligns = _alignments(lines[i + 1])
                header_line = i + 1
                i += 2
                rows: list[tuple[int, list[str]]] = []
                while i < len(lines) and _is_table_row(lines[i]):
                    rows.append((i + 1, _split_row(lines[i])))
                    i += 1
                out.append(_render_table(header, rows, aligns, self, header_line))
                self.stats["table_rows"] += 1 + len(rows)
                continue

            if LIST_ITEM.match(line):
                list_start = i
                block = []
                while i < len(lines) and (LIST_ITEM.match(lines[i]) or lines[i].strip()):
                    if FENCE.match(lines[i]) or HEADING.match(lines[i]):
                        break
                    block.append(lines[i])
                    i += 1
                out.append(self._list(block, list_start + 1))
                continue

            # 普通段落：连续非空行，遇到块级起始就停
            para_lines = [line]
            i += 1
            while i < len(lines) and lines[i].strip() and not starts_block(i):
                para_lines.append(lines[i])
                i += 1
            rendered = self.inline(_join_lines(para_lines))
            # 整段都是被丢弃的远程图片（README 顶部的徽章）时，不留空段落
            if rendered.strip():
                out.append("<p>" + rendered + "</p>")

        return self._restore("\n".join(out))

    def _list(self, block: list[str], start_line: int) -> str:
        parts: list[str] = []
        stack: list[tuple[int, str]] = []
        for offset, raw in enumerate(block):
            self.line = start_line + offset
            if not raw.strip():
                continue
            match = LIST_ITEM.match(raw)
            if not match:
                # 续行：并入上一个 <li>
                parts.append(" " + self.inline(raw.strip()))
                continue
            indent = len(match.group(1))
            tag = "ol" if match.group(2)[0].isdigit() else "ul"
            body = self.inline(match.group(3))
            while stack and indent < stack[-1][0]:
                parts.append(f"</li></{stack[-1][1]}>")
                stack.pop()
            if stack and indent == stack[-1][0] and stack[-1][1] != tag:
                parts.append(f"</li></{stack[-1][1]}>")
                stack.pop()
            if not stack or indent > stack[-1][0]:
                parts.append(f"<{tag}><li>{body}")
                stack.append((indent, tag))
            else:
                parts.append(f"</li><li>{body}")
        while stack:
            parts.append(f"</li></{stack[-1][1]}>")
            stack.pop()
        return "".join(parts)


def _join_lines(lines: list[str]) -> str:
    """合并被硬换行的段落：中文之间不加空格，西文之间加一个空格。"""
    result = lines[0].strip()
    for line in lines[1:]:
        piece = line.strip()
        if not piece:
            continue
        if result and piece and (_is_cjk(result[-1]) or _is_cjk(piece[0])):
            result += piece
        else:
            result += " " + piece
    return result


def _is_cjk(char: str) -> bool:
    code = ord(char)
    return (
        0x4E00 <= code <= 0x9FFF
        or 0x3000 <= code <= 0x303F
        or 0xFF00 <= code <= 0xFFEF
    )


def _pipes_outside_code(line: str) -> list[int]:
    """返回未被反斜杠转义、且不在行内代码里的 | 的位置。"""
    positions: list[int] = []
    in_code = False
    index = 0
    while index < len(line):
        char = line[index]
        if (
            char == "\\"
            and index + 1 < len(line)
            and not in_code
            and line[index + 1] in "|\\"
        ):
            index += 2  # 跳过被转义的字符，\| 不算列分隔（与 _split_row 同一规则）
            continue
        if char == "`":
            in_code = not in_code
        elif char == "|" and not in_code:
            positions.append(index)
        index += 1
    return positions


def _has_unescaped_pipe(line: str) -> bool:
    return bool(_pipes_outside_code(line))


def _ends_with_unescaped_pipe(line: str) -> bool:
    if not line.endswith("|"):
        return False
    backslashes = 0
    index = len(line) - 2
    while index >= 0 and line[index] == "\\":
        backslashes += 1
        index -= 1
    return backslashes % 2 == 0


def _is_delimiter_row(line: str) -> bool:
    """GFM 表格分隔行：`| --- | :---: |` 与 `--- | ---` 都认；单独 `---` 是分隔线不是表格。"""
    if not _has_unescaped_pipe(line):
        return False
    cells = _split_row(line)
    return bool(cells) and all(DELIMITER_CELL.fullmatch(cell) for cell in cells)


def _is_table_start(lines: list[str], index: int) -> bool:
    """渲染与自检共用的表格判定：表头行 + 分隔行，且两者列数一致。"""
    if index + 1 >= len(lines):
        return False
    header = lines[index]
    delimiter = lines[index + 1]
    if not header.strip() or not _is_delimiter_row(delimiter):
        return False
    return len(_split_row(header)) == len(_split_row(delimiter))


def _is_table_row(line: str) -> bool:
    """表格数据行：含未转义管道，且不是新的块级起始（表格到空行/其它块为止）。"""
    if not line.strip() or HEADING.match(line) or FENCE.match(line):
        return False
    if line.lstrip().startswith(">") or LIST_ITEM.match(line) or HR.match(line):
        return False
    return _has_unescaped_pipe(line)


def _suspicious_table(lines: list[str], index: int) -> str | None:
    """看起来像表格却没被识别时返回错误描述，避免像以前那样静默压成段落。"""
    if index + 1 >= len(lines) or _is_table_start(lines, index):
        return None
    header = lines[index]
    delimiter = lines[index + 1]
    if not _is_delimiter_row(delimiter) or not _has_unescaped_pipe(header):
        return None
    header_cells = len(_split_row(header))
    delimiter_cells = len(_split_row(delimiter))
    return (
        f"第 {index + 1} 行疑似表格但未被识别："
        f"表头 {header_cells} 列、分隔行 {delimiter_cells} 列，GFM 要求列数一致"
    )


def _split_row(line: str) -> list[str]:
    """按未转义的 | 拆分表格行；转义管道 \\| 属于单元格内容，不是列分隔。"""
    line = line.strip()
    if line.startswith("|"):
        line = line[1:]
    if _ends_with_unescaped_pipe(line):
        line = line[:-1]
    cells: list[str] = []
    buf: list[str] = []
    in_code = False
    index = 0
    while index < len(line):
        char = line[index]
        if char == "\\" and index + 1 < len(line) and not in_code and line[index + 1] in "|\\":
            buf.append(line[index + 1])
            index += 2
            continue
        if char == "`":
            in_code = not in_code
        if char == "|" and not in_code:
            cells.append("".join(buf))
            buf = []
        else:
            buf.append(char)
        index += 1
    cells.append("".join(buf))
    return [cell.strip() for cell in cells]


def _alignments(line: str) -> list[str]:
    result = []
    for cell in _split_row(line):
        cell = cell.strip()
        if cell.startswith(":") and cell.endswith(":"):
            result.append("center")
        elif cell.endswith(":"):
            result.append("right")
        else:
            result.append("left")
    return result


def _render_table(
    header: list[str],
    rows: list[tuple[int, list[str]]],
    aligns: list[str],
    conv: Converter,
    header_line: int,
) -> str:
    def cell(tag: str, text: str, index: int) -> str:
        align = aligns[index] if index < len(aligns) else "left"
        return f'<{tag} style="text-align:{align}">{conv.inline(text)}</{tag}>'

    conv.line = header_line
    parts = ["<table>", "<thead><tr>"]
    parts += [cell("th", text, index) for index, text in enumerate(header)]
    parts.append("</tr></thead><tbody>")
    for row_line, row in rows:
        if not any(cell.strip() for cell in row):
            continue
        conv.line = row_line
        parts.append("<tr>")
        parts += [cell("td", text, index) for index, text in enumerate(row)]
        parts.append("</tr>")
    parts.append("</tbody></table>")
    return "".join(parts)


# ------------------------------------------------------------------ 自检


def _scan_tables(lines: list[str], label: str) -> tuple[int, list[str]]:
    """按渲染同一套判定统计表格行，并收集「疑似表格但没被识别」的错误。

    代码围栏里的内容不参与判定：那里的 `a | b` / `--- | ---` 是示例文本，不是文档表格。
    """
    rows = 0
    errors: list[str] = []
    index = 0
    in_fence = False
    while index < len(lines):
        line = lines[index]
        if FENCE.match(line):
            in_fence = not in_fence
            index += 1
            continue
        if in_fence:
            index += 1
            continue
        if _is_table_start(lines, index):
            rows += 1
            index += 2
            while index < len(lines) and _is_table_row(lines[index]):
                rows += 1
                index += 1
            continue
        problem = _suspicious_table(lines, index)
        if problem:
            errors.append(f"{label}: {problem}")
        index += 1
    return rows, errors


def check_source_counts(source: str, rendered: str, label: str) -> list[str]:
    errors: list[str] = []
    expected_h2 = len(re.findall(r"^##\s+", source, flags=re.MULTILINE))
    actual_h2 = len(re.findall(r"<h2[ >]", rendered))
    if expected_h2 != actual_h2:
        errors.append(f"{label}: 二级标题 {expected_h2} 个，输出 {actual_h2} 个")
    fence_count = len(re.findall(r"^\s*```", source, flags=re.MULTILINE))
    expected_pre = fence_count // 2
    actual_pre = len(re.findall(r"<pre>", rendered))
    if expected_pre != actual_pre:
        errors.append(f"{label}: 代码块 {expected_pre} 个，输出 {actual_pre} 个")
    expected_rows, table_errors = _scan_tables(source.splitlines(), label)
    errors += table_errors
    actual_rows = len(re.findall(r"<tr>", rendered))
    if expected_rows != actual_rows:
        errors.append(f"{label}: 表格行 {expected_rows} 行，输出 {actual_rows} 行")
    if "<img" in rendered or "<script" in rendered:
        errors.append(f"{label}: 输出里出现了 <img> / <script>")
    return errors


def check_page_placeholders(page: str) -> list[str]:
    """模板与 AboutActivity.themed() 的契约检查。

    构建产物里的 7 个主题 token 要留给运行时替换，所以这里模拟 `themed()` 的替换：
    替换后页面里不能再出现 `{{...}}`（防模板 typo、或正文文档误带占位符）。
    """
    simulated = page
    for token in THEME_TOKENS:
        simulated = simulated.replace(token, "#000000")
    leftovers = sorted(set(re.findall(r"\{\{[^{}]*\}\}", simulated)))
    if leftovers:
        return ["最终页面有未替换的占位符：" + "、".join(leftovers)]
    if "{{" in simulated or "}}" in simulated:
        return ["最终页面残留不完整的 {{ / }} 占位符片段"]
    return []


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description="Markdown → 关于页 HTML（构建期快照）")
    parser.add_argument("--readme", required=True)
    parser.add_argument("--license", required=True)
    parser.add_argument("--notices")
    parser.add_argument("--privacy")
    parser.add_argument("--out", required=True)
    args = parser.parse_args(argv)

    readme_path = Path(args.readme)
    license_path = Path(args.license)
    readme = readme_path.read_text(encoding="utf-8")
    license_text = license_path.read_text(encoding="utf-8")

    conv = Converter()
    body = conv.render(readme, drop_first_h1=True, label=readme_path.name)
    errors = check_source_counts(readme, body, "README.md") + conv.errors
    conv.errors.clear()

    body += "\n<h2 id=\"license\">MIT License</h2>\n"
    body += "<pre><code>" + html.escape(license_text.strip()) + "</code></pre>\n"
    if "MIT License" not in license_text:
        errors.append("LICENSE: 找不到 'MIT License' 标题行")

    for path_value, title, anchor in (
        (args.notices, "第三方组件与许可证", "third-party"),
        (args.privacy, "隐私", "privacy"),
    ):
        if not path_value:
            continue
        path = Path(path_value)
        text = path.read_text(encoding="utf-8")
        section = conv.render(text, drop_first_h1=True, label=path.name)
        errors += check_source_counts(text, section, path.name) + conv.errors
        conv.errors.clear()
        body += f"\n<h2 id=\"{anchor}\">{title}</h2>\n" + section + "\n"

    page = TEMPLATE.replace("{{BODY}}", body)
    errors += check_page_placeholders(page)

    if errors:
        print("md2html.py 自检失败：", file=sys.stderr)
        for error in errors:
            print("  - " + error, file=sys.stderr)
        return 1

    out_path = Path(args.out)
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text(page, encoding="utf-8")
    print(
        f"已生成 {out_path}（{len(page)} 字符；"
        f"标题 {conv.stats['h2']}、代码块 {conv.stats['pre']}、表格行 {conv.stats['table_rows']}）"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
