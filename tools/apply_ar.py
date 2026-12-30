#!/usr/bin/env python3
import os, re

SRC = "app/src/main/java/com/nena/readaloud"
warn = []

def rd(name):
    p = os.path.join(SRC, name)
    if not os.path.exists(p):
        warn.append("找不到文件 " + name)
        return None, p
    return open(p, encoding="utf-8").read(), p

def lines_of(s):
    return [l.strip() for l in s.strip("\n").split("\n") if l.strip()]

def build(lines):
    return re.compile(r"[ \t]*" + r"[ \t]*\r?\n[ \t]*".join(re.escape(l) for l in lines))

def patch(name, old, new, label):
    txt, p = rd(name)
    if txt is None:
        return
    ol = lines_of(old)
    nl = lines_of(new)
    if nl and len(nl) >= len(ol) and build(nl).search(txt):
        print("已应用:", name, label)
        return
    m = build(ol).search(txt)
    if not m:
        if nl:
            warn.append(name + " : " + label)
        else:
            print("已应用:", name, label)
        return
    indent = re.match(r"[ \t]*", m.group(0)).group(0)
    rep = "\n".join(indent + l for l in nl) if nl else ""
    txt = txt[:m.start()] + rep + txt[m.end():]
    open(p, "w", encoding="utf-8").write(txt)
    print("已修改:", name, label)

def remove_all(name, line, label, after=""):
    txt, p = rd(name)
    if txt is None:
        return
    cut = txt.find(after) if after else 0
    if cut < 0:
        cut = 0
    pat = re.compile(r"[ \t]*" + re.escape(line) + r"[ \t]*\r?\n")
    tail, n = pat.subn("", txt[cut:])
    if n:
        open(p, "w", encoding="utf-8").write(txt[:cut] + tail)
        print("已修改:", name, label, "(删除 %d 处)" % n)
    else:
        print("已应用:", name, label)

def finish():
    if warn:
        print("==== 以下几处没有找到要修改的位置(不影响其余修改)====")
        for w in warn:
            print("  - " + w)
    print("完成")

patch("ReaderActivity.kt", """txt.setText(b, TextView.BufferType.SPANNABLE)
spannable = txt.text as? Spannable""", """txt.setText(b, TextView.BufferType.SPANNABLE)
spannable = txt.text as? Spannable
ReaderGrid.justify(txt)""", "逐行对齐(标点挤压 + 字距补齐)")
finish()
