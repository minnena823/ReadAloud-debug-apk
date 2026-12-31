# -*- coding: utf-8 -*-
"""阶段 AY:阅读页正文换成 PageText,并停用旧的 ReaderGrid。可重复运行。"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MAIN = ROOT / "app/src/main"
XML = MAIN / "res/layout/activity_reader.xml"
GRID = MAIN / "java/com/nena/readaloud/ReaderGrid.kt"
MARK = "/* AY:off */"


def read(p):
    return p.read_bytes().decode("utf-8")


def write(p, s):
    p.write_bytes(s.encode("utf-8"))


def patch_xml():
    s = read(XML)
    tag = re.search(r'<([\w.]+)((?:[^<>"]|"[^"]*")*?android:id="@\+id/txt"(?:[^<>"]|"[^"]*")*?)(/?)>', s)
    if not tag:
        print("AY: activity_reader.xml 里没有找到正文控件 txt")
        sys.exit(1)
    if tag.group(1).endswith("PageText"):
        print("AY: 正文控件已经是 PageText,跳过")
        return
    if tag.group(3) != "/":
        print("AY: 正文控件的写法和预期不同,没有修改")
        sys.exit(1)
    a, b = tag.span(1)
    write(XML, s[:a] + "com.nena.readaloud.PageText" + s[b:])
    print("AY: 正文控件已换成 PageText")


def close_paren(s, i):
    d = 0
    for k in range(i, len(s)):
        d += {"(": 1, ")": -1}.get(s[k], 0)
        if d == 0:
            return k
    return -1


def patch_grid():
    """旧排版的无返回值函数直接返回,避免两套排版同时工作;签名不变,调用处照常编译。"""
    if not GRID.exists():
        print("AY: 没有 ReaderGrid.kt,跳过")
        return
    s = read(GRID)
    out, pos, n = [], 0, 0
    for m in re.finditer(r"^[ \t]*(?:(?:internal|public|override|@\w+)\s+)*fun\s+(?:\w+\.)?\w+\s*\(", s, re.M):
        if m.start() < pos:
            continue
        q = close_paren(s, m.end() - 1)
        if q < 0 or "->" in s[m.end():q]:
            continue
        body = re.match(r"\)\s*(?::\s*Unit\s*)?\{", s[q:])
        if not body:
            continue
        k = q + body.end()
        if s.startswith(" " + MARK, k):
            continue
        out.append(s[pos:k] + " " + MARK + " if (true) return\n")
        pos = k
        n += 1
    if n:
        write(GRID, "".join(out) + s[pos:])
    print("AY: ReaderGrid 停用 %d 个函数" % n)


patch_xml()
patch_grid()
