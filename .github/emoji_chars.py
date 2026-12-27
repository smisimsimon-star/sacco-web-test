import glob, re
t = "".join(open(f, encoding="utf-8").read() for f in glob.glob("src/**/*.kt", recursive=True))
# the screens write most emoji as \uXXXX pairs, so turn those back into characters first
t = re.sub(r"\\u([0-9a-fA-F]{4})", lambda m: chr(int(m.group(1), 16)), t)
t = t.encode("utf-16", "surrogatepass").decode("utf-16", "ignore")
keep = sorted({c for c in t if ord(c) > 0x2000} | {chr(0xFE0F), chr(0x200D)})
print(len(keep), "symbols kept")
open("/tmp/chars.txt", "w", encoding="utf-8").write("".join(keep))
