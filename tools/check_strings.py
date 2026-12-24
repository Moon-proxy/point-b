"""Checks that the app's texts are complete in every language: the same strings, plurals and
lists in values (Russian), values-en and values-uk, with the same placeholders."""
import re
import sys
import xml.dom.minidom as minidom

RES = sys.argv[1] if len(sys.argv) > 1 else "app/src/main/res"
LANGS = ["values", "values-en", "values-uk"]


def read(folder):
    doc = minidom.parse("%s/%s/strings.xml" % (RES, folder))
    out = {}
    for tag in ("string", "plurals", "string-array"):
        for el in doc.getElementsByTagName(tag):
            if tag == "string":
                text = "".join(n.data for n in el.childNodes if n.nodeType == n.TEXT_NODE)
                out[el.getAttribute("name")] = sorted(re.findall(r"%\d\$\d*[sd]|%%", text))
            elif tag == "string-array":
                items = el.getElementsByTagName("item")
                out[el.getAttribute("name")] = [i.firstChild.data.split("|")[0] for i in items]
            else:
                out[el.getAttribute("name")] = ["plurals"]
    return out


base = read(LANGS[0])
bad = 0
for lang in LANGS[1:]:
    other = read(lang)
    for name in sorted(set(base) | set(other)):
        if name not in other:
            print("%s: %s is missing" % (lang, name)); bad += 1
        elif name not in base:
            print("%s: %s is not in the Russian texts" % (lang, name)); bad += 1
        elif base[name] != other[name]:
            print("%s: %s differs: %s / %s" % (lang, name, base[name], other[name])); bad += 1
print("texts: %d in %d languages, %d problems" % (len(base), len(LANGS), bad))
sys.exit(1 if bad else 0)
