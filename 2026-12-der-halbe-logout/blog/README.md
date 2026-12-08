# Blogbeitrag: Logout mit Spring Security und Keycloak

Beitrag für rolfsblog.ch. Text in `beitrag.md`, Abbildungen als PNG für den Blog und als SVG-Quelle.

```sh
cd 2026-12-der-halbe-logout/blog
python3 abbildungen.py .                   # SVG-Abbildungen erzeugen
for f in abb-*.svg; do rsvg-convert -z 2 -o "${f%.svg}.png" "$f"; done
python3 vorschau.py . vorschau.html        # Vorschau-Seite mit eingebetteten SVGs
```

Die beiden Screenshots der Keycloak-Admin-Konsole (`abb-2a-*`, `abb-2b-*`) erzeugt
`keycloak-sessions.js` mit Playwright und dem installierten Chrome. Es braucht einen eigenen
Keycloak 26.8.2 mit dem Realm von EduPlanner auf Port 8181. Das Skript registriert dort für
`eduplanner-bff` eine unbenutzte Rückkehradresse, damit kein Aufruf eine laufende Anwendung
erreicht.

```sh
K=~/IdeaProjects/spring-security-praxis/eduplanner/keycloak
docker run -d --name blog-keycloak -p 127.0.0.1:8181:8080 \
  -e KC_BOOTSTRAP_ADMIN_USERNAME=admin -e KC_BOOTSTRAP_ADMIN_PASSWORD=admin \
  -v $K/eduplanner-realm.json:/opt/keycloak/data/import/eduplanner-realm.json:ro \
  -v $K/themes/eduplanner:/opt/keycloak/themes/eduplanner:ro \
  quay.io/keycloak/keycloak:26.8.2 start-dev --import-realm
npm i --prefix /tmp/pw playwright-core
NODE_PATH=/tmp/pw/node_modules node keycloak-sessions.js /tmp/shots
docker rm -f blog-keycloak
```
