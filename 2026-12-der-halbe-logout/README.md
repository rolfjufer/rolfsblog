# Der halbe Logout

Code zum Blogbeitrag «Der halbe Logout» auf rolfsblog.ch:

<https://rolfsblog.ch/der-halbe-logout/>

Die Anwendung ist ein Backend for Frontend (BFF) mit Spring Boot und Keycloak. Das BFF hält die
Tokens auf dem Server. Das Frontend sieht nur das Session-Cookie `JSESSIONID` und das Cookie
`XSRF-TOKEN`. Der Logout beendet die BFF-Session und die SSO-Session bei Keycloak.

Der Text des Beitrags, die Abbildungen und die Vorschau liegen im Ordner [`blog/`](blog/).

## Voraussetzungen

- JDK 25
- Maven 3.9 oder neuer
- Docker mit Compose v2, um die Anwendung mit Keycloak zu starten und die Integrationstests
  auszuführen

Verwendet werden Spring Boot 4.2.0, Spring Security 7.2.0 und Keycloak 26.8.2.

## Bauen und testen

```bash
mvn verify               # Tests ohne Docker
mvn -Pkeycloak verify    # zusätzlich die Integrationstests gegen einen echten Keycloak
```

Die Tests ohne Docker brauchen keinen Keycloak. Die Integrationstests starten Keycloak mit
Testcontainers und spielen die Geschichte aus dem Beitrag nach.

## Starten

```bash
# 1. Keycloak mit dem Realm "eduplanner" starten, etwa 30 Sekunden warten
docker compose up -d

# 2. Anwendung starten
mvn spring-boot:run
```

Danach <http://localhost:8091> öffnen. Die Admin-Konsole von Keycloak liegt unter
<http://localhost:8090/admin> (`admin` / `admin`).

| Benutzer | Passwort |
| --- | --- |
| `alice` | `alice` |
| `bob` | `bob` |

## Die Geschichte nachspielen

Öffne <http://localhost:8091> in einem privaten Browserfenster. Die Seite zeigt «Nicht angemeldet»
und den Knopf «Anmelden».

1. Klicke auf «Anmelden» und melde dich als `alice` an. Die Seite zeigt «Angemeldet als alice».
2. Klicke auf «Halber Logout (nur BFF)». Die Seite zeigt «Nicht angemeldet».
3. Klicke wieder auf «Anmelden». Keycloak fragt kein Passwort ab. Die Seite zeigt sofort
   «Angemeldet als alice».
4. Klicke jetzt auf «Abmelden». Der Browser navigiert zu Keycloak und kommt sofort zurück. Die
   Seite zeigt «Nicht angemeldet».
5. Klicke wieder auf «Anmelden». Jetzt zeigt Keycloak die Login-Seite und fragt das Passwort ab.

Warum ein privates Fenster? Cookies gelten für einen Host, nicht für einen Port. Der Keycloak des
Buchs (Port 8180) hat ebenfalls einen Realm `eduplanner`. Beide Keycloaks setzen deshalb dasselbe
Cookie `KEYCLOAK_IDENTITY` für `localhost`. Im selben Fenster überschreibt der eine Keycloak das
Cookie des anderen.

Der Knopf «Halber Logout» ist nur für diese Vorführung da. Er ignoriert den Header `X-Logout-Url`,
wie viele Anwendungen. Das Cookie `KEYCLOAK_IDENTITY` bleibt deshalb im Browser.

Das Back-Channel-Logout kannst du in der Admin-Konsole prüfen. Melde dich als `alice` an. Öffne
dann im Realm `eduplanner` die Seite «Sessions» und wähle bei der Session von `alice` «Sign out».
Keycloak ruft das BFF auf und beendet so die BFF-Session. Lade danach die Seite neu: Sie zeigt
«Nicht angemeldet».

## Vom Blogbeitrag zum Code

| Abschnitt im Beitrag | Code | Test |
| --- | --- | --- |
| Was ein Logout beenden muss | `index.html`, «Halber Logout» | `KeycloakLogoutIT.theHalfLogoutLetsBobInAsAlice` |
| Der Ablauf eines vollständigen Logouts | `KeycloakLogout`, `index.html` | `KeycloakLogoutIT.rpInitiatedLogoutEndsTheKeycloakSession` |
| Die Konfiguration in Spring Security 7 | `KeycloakLogout`, `SecurityConfig` | `LogoutTest` |
| Logout ohne Session, mit `client_id` | `KeycloakLogout.determineTargetUrl` | `LogoutWithoutSessionTest`, `KeycloakLogoutIT.withoutBffSession…` |
| Was im LogoutFilter passiert | `SecurityConfig`, `addLogoutHandler` | `LogoutTest.logoutRemovesTheStoredTokens` |
| Wenn die SSO-Session anderswo endet | `SecurityConfig`, `oidcLogout` | `KeycloakLogoutIT.backChannelLogout…` |
| Falle 1: Logout per GET | `csrf.spa()` in `SecurityConfig` | `LogoutTest.aGetRequestDoesNotLogOut` |
| Falle 2: Der stille Rückfall | `KeycloakRegistration`, `KeycloakLogout` | `LogoutTest.withoutEndSessionEndpoint…` |
| Falle 3: Die Rückkehradresse bei Keycloak | `keycloak/import/realm-eduplanner.json`, `application.yml` | `ForwardedHeadersTest`, `KeycloakLogoutIT.keycloakRejects…` |
| Falle 4: Ein eigener Filter blockiert das Logout | `LoginAgeFilter` | `LoginAgeFilterTest` |

## Unterschiede zum Beitrag

Der Beitrag zeigt Ausschnitte aus der Kursverwaltung EduPlanner. Dieses Projekt ist kleiner und
weicht in vier Punkten ab:

- **Session-Speicher:** EduPlanner speichert die Sessions mit Spring Session in einer Datenbank.
  Das Cookie heisst dort `SESSION`. Dieses Projekt verwendet die `HttpSession` von Tomcat mit dem
  Cookie `JSESSIONID`. Der `OidcBackChannelLogoutHandler` braucht deshalb keinen anderen
  Cookie-Namen.
- **Session-Registry:** Die `OidcSessionRegistry` liegt im Speicher der Instanz. Mit mehreren
  Instanzen gehört sie in einen gemeinsamen Speicher.
- **Tokens:** Spring Boot hält die Tokens in einer Map im Speicher. Der eigene Logout-Handler in
  `SecurityConfig` entfernt sie.
- **Rückkehradressen:** EduPlanner registriert bei Keycloak `http://localhost:8080/` und
  `http://localhost:4200/`. Dieses Projekt läuft auf Port 8091 und registriert nur
  `http://localhost:8091/`. Den Wert liest `KeycloakLogout` aus `app.public-base-url`.

## Endpunkte

| Pfad | Zugriff | Zweck |
| --- | --- | --- |
| `/` | öffentlich | Frontend mit «Anmelden» und «Abmelden» |
| `/api/me` | angemeldet | Name und E-Mail-Adresse, sonst `401` |
| `/api/csrf` | öffentlich | setzt das Cookie `XSRF-TOKEN` |
| `/logout` (POST) | CSRF-Token | `204` mit der Logout-Adresse von Keycloak im Header `X-Logout-Url` |
| `/logout/connect/back-channel/keycloak` (POST) | Logout-Token von Keycloak | Back-Channel-Logout |
| `/oauth2/authorization/keycloak` | öffentlich | startet den Login bei Keycloak |
