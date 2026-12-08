# Blogbeitrag: Logout mit Spring Security und Keycloak

Beitrag für rolfsblog.ch. Text in `beitrag.md`, Abbildungen als PNG für den Blog und als SVG-Quelle.

```sh
cd 2026-12-der-halbe-logout/blog
python3 abbildungen.py .                   # SVG-Abbildungen erzeugen
for f in abb-*.svg; do rsvg-convert -z 2 -o "${f%.svg}.png" "$f"; done
python3 vorschau.py . vorschau.html        # Vorschau-Seite mit eingebetteten SVGs
```

Die beiden Screenshots der Keycloak-Admin-Konsole (`abb-2a-*`, `abb-2b-*`) erzeugt
`keycloak-sessions.js` mit Playwright und dem installierten Chrome. Das Skript braucht den Keycloak
aus `../compose.yaml`. Es meldet `alice` an und registriert dafür eine unbenutzte Rückkehradresse.
So erreicht kein Aufruf eine laufende Anwendung. Die Registrierung gilt nur bis
`docker compose down`.

```sh
cd 2026-12-der-halbe-logout
docker compose up -d                       # etwa 30 Sekunden warten
npm i --prefix /tmp/pw playwright-core
NODE_PATH=/tmp/pw/node_modules node blog/keycloak-sessions.js blog
docker compose down
```
