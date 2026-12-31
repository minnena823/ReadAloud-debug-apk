#!/usr/bin/env python3
# 修复:删除 VoiceActivity.kt 里被重复插入的函数和代码块
import os

p = "app/src/main/java/com/nena/readaloud/VoiceActivity.kt"

def block_end(t, open_idx):
    depth = 0
    i = open_idx
    while i < len(t):
        c = t[i]
        if c == "{":
            depth += 1
        elif c == "}":
            depth -= 1
            if depth == 0:
                end = i + 1
                if end < len(t) and t[end] == "\r":
                    end += 1
                if end < len(t) and t[end] == "\n":
                    end += 1
                return end
        i += 1
    return -1

def dedup_fun(t, sig):
    removed = 0
    first = t.find(sig)
    if first < 0:
        return t, 0
    while True:
        nxt = t.find(sig, first + len(sig))
        if nxt < 0:
            break
        ls = t.rfind("\n", 0, nxt) + 1
        end = block_end(t, nxt + len(sig) - 1)
        if end < 0:
            break
        t = t[:ls] + t[end:]
        removed += 1
    return t, removed

def dedup_pick(t):
    marker = "val pickV = link("
    removed = 0
    first = t.find(marker)
    if first < 0:
        return t, 0
    while True:
        nxt = t.find(marker, first + len(marker))
        if nxt < 0:
            break
        st = t.rfind('if (kind == "edge") {', 0, nxt)
        if st < 0 or st < first:
            break
        ls = t.rfind("\n", 0, st) + 1
        end = block_end(t, t.index("{", st))
        if end < 0:
            break
        t = t[:ls] + t[end:]
        removed += 1
    return t, removed

if not os.path.exists(p):
    print("找不到 VoiceActivity.kt")
else:
    t = open(p, encoding="utf-8").read()
    total = 0
    for sig in [
        "private fun withRemove(row: View, m: VoiceModel): View {",
        "private fun edgeName(k: String, v: String): String {",
        "private fun edgeVoices(k: String): List<Pair<String, String>> = when (k) {",
    ]:
        t, n = dedup_fun(t, sig)
        total += n
    t, n = dedup_pick(t)
    total += n
    if total:
        open(p, "w", encoding="utf-8").write(t)
    print("修复完成,删除重复内容 %d 处" % total)
