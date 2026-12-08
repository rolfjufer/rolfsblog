"""Builds the preview page of the blog post from beitrag.md and the SVG figures (small Markdown subset)."""
import base64
import html
import re
import sys
from pathlib import Path

SRC = Path(sys.argv[1])
OUT = Path(sys.argv[2])
md = (SRC / "beitrag.md").read_text(encoding="utf-8")


def inline(s):
    s = html.escape(s, quote=False)
    s = re.sub(r"`([^`]+)`", r"<code>\1</code>", s)
    s = re.sub(r"\[([^\]]+)\]\((https?://[^)]+)\)", r'<a href="\2" target="_blank" rel="noopener">\1</a>', s)
    s = re.sub(r"\*\*([^*]+)\*\*", r"<strong>\1</strong>", s)
    s = re.sub(r"\*([^*]+)\*", r"<em>\1</em>", s)
    return s


def figure(alt, src):
    if src.endswith((".jpg", ".jpeg")):
        # Photo: embedded as data URI, so the preview stays a single file; the alt text is no caption.
        data = base64.b64encode((SRC / src).read_bytes()).decode("ascii")
        return (f'<figure class="hero"><img src="data:image/jpeg;base64,{data}" '
                f'alt="{html.escape(alt)}"></figure>')
    if src.endswith(".png") and not (SRC / src.replace(".png", ".svg")).exists():
        # Screenshot without SVG source: embedded as data URI, with the alt text as caption.
        data = base64.b64encode((SRC / src).read_bytes()).decode("ascii")
        return (f'<figure><img class="shot" src="data:image/png;base64,{data}" alt="{html.escape(alt)}">'
                f'<figcaption>{inline(alt)}</figcaption></figure>')
    svg = (SRC / src.replace(".png", ".svg")).read_text(encoding="utf-8")
    svg = re.sub(r'^<svg xmlns="http://www.w3.org/2000/svg"', '<svg', svg)
    return f'<figure><div class="fig">{svg}</div><figcaption>{inline(alt)}</figcaption></figure>'


out, para, lines = [], [], md.splitlines()
title = ""
subtitle = ""
i = 0


def flush():
    if para:
        out.append(f"<p>{inline(' '.join(para))}</p>")
        para.clear()


in_book = False
while i < len(lines):
    ln = lines[i]
    if ln.startswith("```"):
        flush()
        lang = ln[3:].strip() or "text"
        body = []
        i += 1
        while not lines[i].startswith("```"):
            body.append(lines[i])
            i += 1
        out.append(f'<pre class="code" data-lang="{lang}"><code>{html.escape(chr(10).join(body), quote=False)}</code></pre>')
    elif ln.startswith("# "):
        flush()
        title = ln[2:]
        # An italic line right after the title is its subtitle.
        j = i + 1
        while j < len(lines) and not lines[j].strip():
            j += 1
        if j < len(lines) and re.fullmatch(r"\*[^*]+\*", lines[j].strip()):
            subtitle = lines[j].strip()[1:-1]
            i = j
    elif ln.startswith("## "):
        flush()
        if in_book:
            out.append("</aside>")
            in_book = False
        if ln[3:].startswith("Mehr davon im Buch"):
            out.append('<aside class="book"><p class="eyebrow">In Arbeit</p>')
            in_book = True
        out.append(f"<h2>{inline(ln[3:])}</h2>")
    elif ln.startswith("### "):
        flush()
        out.append(f"<h3>{inline(ln[4:])}</h3>")
    elif m := re.match(r"!\[([^\]]*)\]\(([^)]+)\)", ln):
        flush()
        out.append(figure(m.group(1), m.group(2)))
    elif ln.startswith("|"):
        flush()
        rows = []
        while i < len(lines) and lines[i].startswith("|"):
            rows.append([c.strip() for c in lines[i].strip("|").split("|")])
            i += 1
        head, body = rows[0], rows[2:]
        t = "<div class=\"table\"><table><thead><tr>" + "".join(f"<th>{inline(c)}</th>" for c in head) + "</tr></thead><tbody>"
        t += "".join("<tr>" + "".join(f"<td>{inline(c)}</td>" for c in r) + "</tr>" for r in body)
        out.append(t + "</tbody></table></div>")
        continue
    elif ln.startswith("- "):
        flush()
        items = []
        while i < len(lines) and lines[i].startswith("- "):
            items.append(lines[i][2:])
            i += 1
            while i < len(lines) and lines[i].startswith("  ") and lines[i].strip():
                items[-1] += " " + lines[i].strip()
                i += 1
        out.append('<ul class="takeaways">' + "".join(f"<li>{inline(x)}</li>" for x in items) + "</ul>")
        continue
    elif re.match(r"\d+\. ", ln):
        flush()
        items = []
        while i < len(lines) and (m := re.match(r"\d+\. (.*)", lines[i])):
            items.append(m.group(1))
            i += 1
            while i < len(lines) and lines[i].startswith("   ") and lines[i].strip():
                items[-1] += " " + lines[i].strip()
                i += 1
        out.append("<ol>" + "".join(f"<li>{inline(x)}</li>" for x in items) + "</ol>")
        continue
    elif ln.startswith(">"):
        flush()
        quote = []
        while i < len(lines) and lines[i].startswith(">"):
            quote.append(lines[i][1:].strip())
            i += 1
        parts = [" ".join(x.split("\n")) for x in "\n".join(quote).split("\n\n")]
        body = "".join(f"<p>{inline(part)}</p>" for part in parts if part.strip())
        out.append(f'<aside class="note">{body}</aside>')
        continue
    elif not ln.strip():
        flush()
    else:
        para.append(ln.strip())
    i += 1
flush()
if in_book:
    out.append("</aside>")

intro_end = next(k for k, s in enumerate(out) if s.startswith("<h2>"))
lede, rest = out[:intro_end], out[intro_end:]
hero = lede.pop(0) if lede and lede[0].startswith('<figure class="hero"') else ""

page = f"""<title>{html.escape(title)}</title>
<meta name="claude:viewport-fit-sides" content="cover">
<link rel="preconnect" href="https://fonts.googleapis.com">
<link rel="stylesheet" href="https://fonts.googleapis.com/css2?family=Inter:wght@400;500;600;700&family=Space+Grotesk:wght@500;600;700&family=JetBrains+Mono:wght@400;600&display=swap">
<style>
/* Layout: one reading column (~68ch); figures and code may run a little wider. */
:root {{
  --bg: #f6f8f4; --surface: #ffffff; --fg: #1f2d25; --muted: #5f6b64; --rule: #dbe3d7;
  --accent: #355e46; --accent-soft: #e6eee2; --warn: #a8472a; --code-bg: #18241d; --code-fg: #e3ebe0;
  --d-bg: #f7f8f5; --d-card: #ffffff; --d-ink: #26372e; --d-muted: #6b7570; --d-line: #b9c6b5;
  --d-soft: #eaf0e7; --d-accent: #355e46; --d-warn: #a8472a; --d-warnsoft: #f8e9e3;
  --font-body: Inter, ui-sans-serif, -apple-system, "Segoe UI", sans-serif;
  --font-head: "Space Grotesk", Inter, ui-sans-serif, sans-serif;
  --font-mono: "JetBrains Mono", ui-monospace, SFMono-Regular, Menlo, monospace;
}}
@media (prefers-color-scheme: dark) {{ :root:not([data-theme="light"]) {{
  --bg: #121a15; --surface: #1a241e; --fg: #e3ebe0; --muted: #9aa79f; --rule: #2c3a31;
  --accent: #8cc19d; --accent-soft: #20342a; --warn: #e59a7d; --code-bg: #0c120e; --code-fg: #e3ebe0;
  --d-bg: #1a241e; --d-card: #121a15; --d-ink: #e3ebe0; --d-muted: #9aa79f; --d-line: #3d5045;
  --d-soft: #20342a; --d-accent: #8cc19d; --d-warn: #e59a7d; --d-warnsoft: #3a2219; color-scheme: dark; }} }}
:root[data-theme="dark"] {{
  --bg: #121a15; --surface: #1a241e; --fg: #e3ebe0; --muted: #9aa79f; --rule: #2c3a31;
  --accent: #8cc19d; --accent-soft: #20342a; --warn: #e59a7d; --code-bg: #0c120e; --code-fg: #e3ebe0;
  --d-bg: #1a241e; --d-card: #121a15; --d-ink: #e3ebe0; --d-muted: #9aa79f; --d-line: #3d5045;
  --d-soft: #20342a; --d-accent: #8cc19d; --d-warn: #e59a7d; --d-warnsoft: #3a2219; color-scheme: dark; }}
body {{ background: var(--bg); color: var(--fg); font: 17px/1.7 var(--font-body);
  padding-left: max(16px, env(safe-area-inset-left, 0px)); padding-right: max(16px, env(safe-area-inset-right, 0px)); }}
main {{ max-width: 46rem; margin: 0 auto; padding-block: 56px 96px; }}
.kicker {{ font: 600 12px/1 var(--font-mono); letter-spacing: .14em; text-transform: uppercase; color: var(--accent); margin: 0 0 18px; }}
h1 {{ font: 700 clamp(2rem, 5vw, 3rem)/1.08 var(--font-head); letter-spacing: -.03em; margin: 0 0 28px; text-wrap: balance; }}
h2 {{ font: 650 1.6rem/1.2 var(--font-head); letter-spacing: -.02em; margin: 56px 0 14px; text-wrap: balance; }}
h3 {{ font: 650 1.2rem/1.3 var(--font-head); margin: 36px 0 8px; color: var(--accent); }}
p {{ margin: 0 0 18px; }}
.lede p:first-child {{ font-size: 1.2rem; line-height: 1.6; }}
.subtitle {{ font: 500 clamp(1.1rem, 2.6vw, 1.35rem)/1.35 var(--font-head); color: var(--muted); margin: -12px 0 32px; text-wrap: balance; }}
aside.note {{ background: var(--accent-soft); border-left: 3px solid var(--accent); border-radius: 0 10px 10px 0; padding: 4px 22px; margin: 24px 0; }}
.lede {{ border-left: 3px solid var(--accent); padding-left: 22px; margin-bottom: 8px; }}
a {{ color: var(--accent); text-underline-offset: 3px; }}
a:focus-visible {{ outline: 3px solid var(--accent); outline-offset: 3px; }}
code {{ font: .86em var(--font-mono); background: var(--accent-soft); padding: .1em .35em; border-radius: 4px; overflow-wrap: anywhere; }}
pre.code {{ background: var(--code-bg); color: var(--code-fg); border-radius: 10px; padding: 18px 20px; overflow-x: auto;
  font: 13.5px/1.6 var(--font-mono); margin: 22px 0 26px; position: relative; }}
pre.code::before {{ content: attr(data-lang); position: absolute; top: 8px; right: 12px; font-size: 11px; letter-spacing: .1em;
  text-transform: uppercase; opacity: .5; }}
pre.code code {{ background: none; padding: 0; font: inherit; overflow-wrap: normal; }}
figure {{ margin: 30px 0 34px; }}
figure.hero {{ margin: 0 0 36px; }}
img.shot {{ display: block; width: 100%; height: auto; border: 1px solid var(--rule); border-radius: 10px; }}
figure.hero img {{ display: block; width: 100%; height: auto; border-radius: 14px; }}
.fig {{ overflow-x: auto; border: 1px solid var(--rule); border-radius: 12px; background: var(--d-bg); }}
.fig svg {{ display: block; width: 100%; min-width: 560px; height: auto; }}
figcaption {{ font-size: .88rem; color: var(--muted); margin-top: 10px; }}
.table {{ overflow-x: auto; margin: 22px 0 26px; }}
table {{ border-collapse: collapse; width: 100%; font-size: .93rem; min-width: 520px; }}
th, td {{ text-align: left; padding: 10px 12px; border-bottom: 1px solid var(--rule); vertical-align: top; }}
th {{ font: 600 .78rem var(--font-mono); letter-spacing: .06em; text-transform: uppercase; color: var(--muted); }}
ul.takeaways {{ list-style: none; padding: 0; margin: 18px 0; display: grid; gap: 10px; }}
ul.takeaways li {{ background: var(--surface); border: 1px solid var(--rule); border-radius: 10px; padding: 12px 16px 12px 44px; position: relative; }}
ul.takeaways li::before {{ content: "✓"; position: absolute; left: 16px; top: 12px; color: var(--accent); font-weight: 700; }}
aside.book {{ margin-top: 64px; background: var(--accent-soft); border-radius: 14px; padding: 28px 30px 12px; }}
aside.book h2 {{ margin-top: 0; }}
.eyebrow {{ font: 600 12px/1 var(--font-mono); letter-spacing: .14em; text-transform: uppercase; color: var(--accent); margin-bottom: 12px; }}
@media (max-width: 520px) {{ body {{ font-size: 16px; }} aside.book {{ padding: 22px 18px 6px; }} }}
</style>
<main>
<p class="kicker">rolfsblog.ch · Spring Security</p>
<h1>{inline(title)}</h1>
{f'<p class="subtitle">{inline(subtitle)}</p>' if subtitle else ""}
{hero}
<div class="lede">{"".join(lede)}</div>
{"".join(rest)}
</main>
"""
OUT.write_text(page, encoding="utf-8")
print(OUT)
