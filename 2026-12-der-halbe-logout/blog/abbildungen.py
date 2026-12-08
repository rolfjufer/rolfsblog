"""Generates the four SVG figures of the logout blog post.

Colours use style="...:var(--token, fallback)": inline in the preview page they follow the page's
theme tokens, as standalone files (img in the blog) they fall back to the light EduPlanner palette.
"""
import sys
from pathlib import Path

OUT = Path(sys.argv[1])

C = {
    "ink": "var(--d-ink, #26372e)",
    "muted": "var(--d-muted, #6b7570)",
    "line": "var(--d-line, #b9c6b5)",
    "card": "var(--d-card, #ffffff)",
    "soft": "var(--d-soft, #eaf0e7)",
    "accent": "var(--d-accent, #355e46)",
    "warn": "var(--d-warn, #a8472a)",
    "warnsoft": "var(--d-warnsoft, #f8e9e3)",
    "bg": "var(--d-bg, #f7f8f5)",
}
FONT = "Inter, ui-sans-serif, -apple-system, 'Segoe UI', sans-serif"
MONO = "ui-monospace, SFMono-Regular, Menlo, monospace"


def svg(w, h, label, body):
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w} {h}" role="img" '
        f'aria-label="{label}" font-family="{FONT}" style="background:{C["bg"]}">\n'
        '<defs>'
        f'<marker id="a" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">'
        f'<path d="M0,0 L10,5 L0,10 z" style="fill:{C["ink"]}"/></marker>'
        f'<marker id="g" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">'
        f'<path d="M0,0 L10,5 L0,10 z" style="fill:{C["accent"]}"/></marker>'
        f'<marker id="w" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">'
        f'<path d="M0,0 L10,5 L0,10 z" style="fill:{C["warn"]}"/></marker>'
        '</defs>\n'
        f'{body}</svg>\n'
    )


def box(x, y, w, h, fill="card", stroke="line", rx=10, sw=1.5):
    return (f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{rx}" '
            f'style="fill:{C[fill]};stroke:{C[stroke]};stroke-width:{sw}"/>\n')


def text(x, y, s, size=13, color="ink", weight=400, anchor="start", mono=False):
    fam = f' font-family="{MONO}"' if mono else ""
    return (f'<text x="{x}" y="{y}" font-size="{size}" font-weight="{weight}" text-anchor="{anchor}"{fam} '
            f'style="fill:{C[color]}">{s}</text>\n')


def line(x1, y1, x2, y2, color="ink", marker="a", dash=False, sw=1.5):
    d = ';stroke-dasharray:5 4' if dash else ''
    m = f' marker-end="url(#{marker})"' if marker else ''
    return (f'<line x1="{x1}" y1="{y1}" x2="{x2}" y2="{y2}" '
            f'style="stroke:{C[color]};stroke-width:{sw}{d}"{m}/>\n')


def badge(cx, cy, n, color="accent"):
    return (f'<circle cx="{cx}" cy="{cy}" r="12" style="fill:{C[color]}"/>\n'
            f'<text x="{cx}" y="{cy + 4.5}" font-size="13" font-weight="700" text-anchor="middle" '
            f'style="fill:{C["card"]}">{n}</text>\n')


# 1 -- three states after the login, and what each logout ends
b = ""
COLS = [(320, "1", "SSO-Session", "bei Keycloak", "Cookie KEYCLOAK_IDENTITY", "accent"),
        (550, "2", "BFF-Session", "im BFF", "Cookie SESSION", "accent"),
        (780, "3", "Access Token", "beim Notendienst", "gilt 5 Minuten", "warn")]
for cx, n, title, where, trace, color in COLS:
    b += box(cx - 105, 20, 210, 104)
    b += badge(cx - 105, 20, n, color)
    b += text(cx, 54, title, 15, weight=650, anchor="middle")
    b += text(cx, 78, where, 12.5, "muted", anchor="middle")
    b += text(cx, 104, trace, 12, "muted", anchor="middle")

ROWS = [(150, "Halbes Logout", "nur POST /logout im BFF",
         [("✗ bleibt aktiv", "warn"), ("✓ endet", "accent"), ("✗ gilt weiter", "warn")]),
        (240, "Vollständiges Logout", "plus RP-initiiertes Logout",
         [("✓ endet", "accent"), ("✓ endet", "accent"), ("◷ gilt bis zum Ablauf", "warn")])]
for y, label, sub, cells in ROWS:
    b += box(20, y, 880, 72, "bg", "line", rx=10)
    b += text(36, y + 32, label, 14, weight=650)
    b += text(36, y + 54, sub, 12, "muted")
    for (cx, *_), (word, color) in zip(COLS, cells):
        fill, stroke = ("soft", "accent") if color == "accent" else ("warnsoft", "warn")
        b += box(cx - 95, y + 14, 190, 44, fill, stroke, rx=8)
        b += text(cx, y + 41, word, 13.5, color, 700, "middle")
(OUT / "abb-1-zustaende.svg").write_text(svg(
    920, 330, "Drei Zustände nach dem Login: die SSO-Session bei Keycloak, die BFF-Session und ein "
    "Access Token beim Notendienst. Ein halbes Logout beendet nur die BFF-Session. Ein vollständiges "
    "Logout beendet auch die SSO-Session; das Access Token gilt bis zu seinem Ablauf.", b))

# 2 -- sequence of the RP-initiated logout
L = {"Browser": 110, "EduPlanner-BFF": 400, "Keycloak": 690}
b = ""
for name, x in L.items():
    fill, stroke = ("soft", "accent") if name == "Keycloak" else ("card", "line")
    b += box(x - 85, 16, 170, 40, fill, stroke, rx=8)
    b += text(x, 41, name, 14, weight=650, anchor="middle")
    b += line(x, 56, x, 452, "line", None)


def msg(y, a, z, n, label, color="ink", marker="a", dash=False):
    xa, xz = L[a], L[z]
    s = line(xa, y, xz + (-4 if xz > xa else 4), y, color, marker, dash)
    mid = (xa + xz) / 2
    s += text(mid, y - 9, f"{n}  {label}", 12.5, color, 600 if color != "ink" else 500, "middle")
    return s


def note(x, y, w, n, label, color="ink", fill="card", stroke="line"):
    return box(x - w / 2, y - 17, w, 34, fill, stroke, rx=7) + text(x, y + 4.5, f"{n}  {label}", 12.5, color, 500, "middle")


b += msg(100, "Browser", "EduPlanner-BFF", 1, "POST /logout mit CSRF-Token")
b += note(400, 145, 250, 2, "Session beenden, Tokens löschen")
b += msg(200, "EduPlanner-BFF", "Browser", 3, "204, X-Logout-Url")
b += msg(255, "Browser", "Keycloak", 4, "GET end_session_endpoint?id_token_hint=…  (Top-Level)", "accent", "g")
b += box(590, 274, 200, 54, "soft", "accent", rx=7)
b += text(690, 296, "5  Adresse prüfen,", 12.5, "accent", 500, "middle")
b += text(690, 315, "SSO-Session beenden", 12.5, "accent", 500, "middle")
b += msg(375, "Keycloak", "Browser", 6, "302 post_logout_redirect_uri")
b += msg(425, "Browser", "EduPlanner-BFF", 7, "GET /  (nicht mehr angemeldet)")
(OUT / "abb-2-ablauf.svg").write_text(svg(
    800, 466, "Ablauf: Das BFF beendet seine Session und gibt die Logout-URL zurück. Der Browser "
    "navigiert zu Keycloak, Keycloak beendet die SSO-Session und leitet zurück.", b))

# 3 -- LogoutFilter
b = ""
b += box(20, 120, 120, 52)
b += text(80, 151, "POST /logout", 12.5, weight=600, anchor="middle", mono=True)
b += box(176, 108, 124, 76)
b += text(238, 138, "CsrfFilter", 14, weight=650, anchor="middle")
b += text(238, 160, "ohne Token: 403", 12, "muted", anchor="middle")
b += line(140, 146, 172, 146)

b += box(336, 40, 290, 222, fill="soft", stroke="accent")
b += text(352, 64, "LogoutFilter", 14, "accent", 700)
rows = [("1", "eigene Handler, CsrfLogoutHandler,", "deleteCookies()"),
        ("2", "SecurityContextLogoutHandler", "Session invalidieren, Kontext leeren"),
        ("3", "LogoutSuccessEventPublishing-", "LogoutHandler: Event veröffentlichen")]
for i, (n, t1, t2) in enumerate(rows):
    y = 80 + i * 58
    b += box(352, y, 258, 48, rx=7)
    b += text(366, y + 21, n, 13, "accent", 700)
    b += text(384, y + 21, t1, 12, weight=600)
    b += text(384, y + 38, t2, 12, "muted")
    if i:
        b += line(481, y - 10, 481, y - 2)
b += line(300, 146, 332, 146)

b += box(662, 108, 128, 76, fill="soft", stroke="accent")
b += text(726, 136, "LogoutSuccess-", 13, weight=650, anchor="middle")
b += text(726, 153, "Handler", 13, weight=650, anchor="middle")
b += text(726, 172, "Keycloak-URL", 12, "muted", anchor="middle")
b += line(626, 246, 700, 246, "ink", None) + line(700, 246, 700, 188)

b += f'<path d="M 400 40 C 400 6, 726 6, 726 104" style="fill:none;stroke:{C["accent"]};stroke-width:2;stroke-dasharray:6 4" marker-end="url(#g)"/>\n'
b = '<g transform="translate(0,24)">\n' + b + '</g>\n'
b += text(563, 17, "Authentication, vor den Handlern gelesen", 12.5, "accent", 650, "middle")
(OUT / "abb-3-logoutfilter.svg").write_text(svg(
    810, 300, "Der LogoutFilter liest die Authentication, ruft drei Gruppen von Handlern auf und gibt "
    "dieselbe Authentication an den LogoutSuccessHandler.", b))

# 4 -- the three paths of KeycloakLogout
b = ""
b += box(20, 118, 170, 64)
b += text(105, 145, "KeycloakLogout", 13, weight=650, anchor="middle")
b += text(105, 165, "nach POST /logout", 12, "muted", anchor="middle")


def diamond(cx, cy, lines_):
    s = (f'<polygon points="{cx},{cy - 62} {cx + 96},{cy} {cx},{cy + 62} {cx - 96},{cy}" '
         f'style="fill:{C["card"]};stroke:{C["ink"]};stroke-width:1.5"/>\n')
    y = cy - 8 * (len(lines_) - 1)
    for ln_, mono in lines_:
        s += text(cx, y + 4, ln_, 12, weight=600 if mono else 400, anchor="middle", mono=mono)
        y += 16
    return s


b += diamond(330, 150, [("end_session_", True), ("endpoint", True), ("vorhanden?", False)])
b += diamond(580, 150, [("OidcUser in der", False), ("Authentication?", False)])
b += line(190, 150, 230, 150)
b += line(426, 150, 480, 150, "accent", "g")
b += text(453, 142, "ja", 13, "accent", 700, "middle")

b += box(710, 20, 230, 84, fill="soft", stroke="accent")
b += text(825, 48, "id_token_hint", 14, "accent", 700, "middle", mono=True)
b += text(825, 70, "SSO-Session endet", 12, "ink", anchor="middle")
b += text(825, 88, "ohne Rückfrage", 12, "muted", anchor="middle")
b += line(628, 108, 706, 64, "accent", "g")
b += text(660, 76, "ja", 13, "accent", 700, "middle")

b += box(710, 196, 230, 84, fill="soft", stroke="accent")
b += text(825, 224, "client_id", 14, "accent", 700, "middle", mono=True)
b += text(825, 246, "Keycloak fragt nach,", 12, "ink", anchor="middle")
b += text(825, 264, "SSO-Session endet nach dem Klick", 12, "muted", anchor="middle")
b += line(628, 192, 706, 236, "accent", "g")
b += text(612, 262, "nein, keine Session", 13, "accent", 700, "middle")

b += box(215, 262, 230, 84, fill="warnsoft", stroke="warn")
b += text(330, 290, "Rückfall auf /", 14, "warn", 700, "middle")
b += text(330, 312, "nur die BFF-Session endet", 12, "ink", anchor="middle")
b += text(330, 330, "kein Fehler, nur Warnung beim Start", 12, "warn", 600, "middle")
b += line(330, 212, 330, 258, "warn", "w")
b += text(350, 240, "nein", 13, "warn", 700, "start")
(OUT / "abb-4-rueckfall.svg").write_text(svg(
    960, 366, "Die drei Wege von KeycloakLogout: Mit OidcUser sendet er id_token_hint, ohne Session "
    "client_id. Fehlt der end_session_endpoint, fällt er still auf / zurück. Je nach RedirectStrategy "
    "antwortet das BFF mit 204 und X-Logout-Url oder mit 302.", b))
print("ok")
