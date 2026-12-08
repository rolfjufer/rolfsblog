# Der halbe Logout

*Spring Security 7, Keycloak und die vergessene SSO-Session*

![Ein Mann sitzt am Schulungs-PC und schaut irritiert auf den Bildschirm. Die Anwendung zeigt ihn als angemeldet, aber mit dem Profil von Alice.](abb-0-titel.jpg)

Freitag, 16.30 Uhr, in einem Weiterbildungszentrum. Alice besucht hier einen Kurs in
Projektmanagement. Im Kurs arbeiten alle Teilnehmenden an den PCs im Schulungsraum 3. Diese PCs
gehören niemandem persönlich. Jeder Kurs, welcher in diesem Raum stattfindet, benutzt dieselben
PCs.

Der Kurs endet heute mit einer Schlussprüfung. Die Teilnehmenden beantworten Multiple-Choice-Fragen
am PC. Eine Viertelstunde danach sind die Noten verfügbar. Alle können ihre Note in der Kursverwaltung
des Zentrums abrufen.

Alice will ihre Note vor dem Heimweg sehen. Sie öffnet im Browser die Kursverwaltung und klickt auf
«Anmelden». Der Browser zeigt die Login-Seite von Keycloak, und Alice gibt ihr Passwort ein. Sie
hat die Prüfung bestanden. Zufrieden klickt sie auf «Abmelden», sieht die Startseite und geht nach
Hause. Den Browser lässt sie offen.

16.45 Uhr. Im selben Raum beginnt ein Abendkurs. Bob setzt sich an den PC von Alice und will vor
dem Kurs seinen Stundenplan prüfen. Im selben Browser klickt er auf «Anmelden» und wartet auf die
Login-Seite. Diese erscheint nicht. Stattdessen zeigt die Kursverwaltung oben rechts den Namen
«Alice» und darunter ihre Prüfungsnote. Bob hat kein Passwort eingegeben und ist trotzdem
angemeldet, und zwar als Alice.

Am Montag meldet Bob den Vorfall. Die Ursache für dieses ungewollte Verhalten ist schwer zu finden.
Das Entwicklungsteam prüft den Logout-Knopf, und dieser beendet die Session der Kursverwaltung wie
geplant. Nach dem Klick auf «Abmelden» erscheint die Startseite. Nichts zeigt auf ein Problem hin.

Was ist passiert? Beim Login hatte die Kursverwaltung das Passwort nicht selbst geprüft. Sie
leitete den Browser zu Keycloak weiter, und Alice gab dort ihr Passwort ein. Keycloak startete eine
eigene Session für Alice und setzte dafür ein Cookie im Browser. Danach schickte Keycloak den
Browser zurück, und die Kursverwaltung startete ihre Session.

Nach dem Login gab es also zwei Sessions: eine in der Kursverwaltung und eine bei Keycloak. Der
Logout-Knopf hat funktioniert, aber nur zur Hälfte. Die Kursverwaltung hat ihre Session beendet.
Die Session bei Keycloak blieb gültig, und ihr Cookie lag noch im Browser des PCs. Bobs Klick
führte den Browser zu Keycloak, und der Browser sendete dieses Cookie mit. Für Keycloak war das
deshalb eine normale Anmeldung von Alice ohne Passwort, wie bei Single Sign-on üblich.

Dieser Beitrag behandelt das Logout als Sicherheitsschritt. Eine Person verlässt einen Rechner,
welchen auch andere Personen benutzen, etwa im Schulungsraum, am Schalter oder im Spital. Nach dem
Logout darf niemand mehr mit ihrer Anmeldung arbeiten. Ein lokales Logout aus einer einzelnen
Anwendung auf dem eigenen Gerät ist ein anderer Fall und nicht das Thema dieses Beitrags.

Wie ein Logout diese Falle vermeidet, zeige ich in zwei Kapiteln meines Buchs *Spring Security in
der Praxis*. Dieser Beitrag fasst sie in vier Fragen zusammen:

1. Was muss ein Logout beenden?
2. Wie konfigurierst du das in Spring Security 7?
3. Welche Fallen gibt es dabei?
4. Wie beweist ein Test, dass das Logout wirklich wirkt?

Einige Beispiele stammen aus EduPlanner, der Kursverwaltung aus dem Buch. EduPlanner hat ein
Angular-Frontend und arbeitet als Backend for Frontend (BFF). Die Spring-Anwendung hält die Tokens
auf dem Server, und das Frontend sieht nur ein Session-Cookie.

Den lauffähigen Code zu diesem Beitrag findest du auf GitHub:
[github.com/rolfjufer/rolfsblog](https://github.com/rolfjufer/rolfsblog/tree/main/2026-12-der-halbe-logout). Er ist ein kleines BFF mit wenigen Zeilen JavaScript.
Er enthält jeden Ausschnitt aus diesem Beitrag, mit Tests. Getestet ist er mit Spring Security
7.2.0, Spring Boot 4.2.0 und Keycloak 26.8.2.

## Was ein Logout beenden muss

Beim Login entstehen drei Dinge an drei Orten. Alices Weg zeigt, woher sie kommen:

1. **Die SSO-Session bei Keycloak.** Alice klickt in der Kursverwaltung auf «Anmelden». Das BFF
   leitet ihren Browser zur Login-Seite von Keycloak weiter. Dort gibt Alice ihr Passwort ein.
   Keycloak legt nun eine SSO-Session an und speichert sie auf dem Keycloak-Server. Zusätzlich setzt
   Keycloak in Alices Browser das Cookie `KEYCLOAK_IDENTITY`. Dieses Cookie gehört zur Adresse von
   Keycloak. Der Browser sendet es deshalb nur an Keycloak, nie an das BFF.
2. **Die BFF-Session.** Keycloak schickt den Browser mit einem einmaligen Code zurück zum BFF. Das
   BFF tauscht diesen Code bei Keycloak gegen Tokens. Die Tokens speichert das BFF in seiner eigenen
   Session auf dem Server. In Alices Browser setzt das BFF das Cookie `SESSION`. Dieses Cookie gehört
   zur Adresse der Kursverwaltung. Die Tokens selbst erhält der Browser nie.
3. **Ein Access Token beim Notendienst.** Alice öffnet ihre Kursnoten. Das BFF fragt dafür den
   Notendienst und sendet ein Access Token mit. Der Notendienst prüft das Token selbst. Keycloak
   fragt er dabei nicht.

Nach dem Login liegen in Alices Browser also zwei Cookies von zwei verschiedenen Servern:

| Cookie | Wer setzt es? | An wen sendet es der Browser? | Worauf verweist es? |
|---|---|---|---|
| `KEYCLOAK_IDENTITY` | Keycloak | nur an Keycloak | SSO-Session auf dem Keycloak-Server |
| `SESSION` | BFF | nur an das BFF | BFF-Session mit den Tokens |

![Drei Zustände nach dem Login: die SSO-Session bei Keycloak mit dem Cookie KEYCLOAK_IDENTITY, die BFF-Session mit dem Cookie SESSION und ein Access Token beim Notendienst. Ein halbes Logout beendet nur die BFF-Session. Ein vollständiges Logout beendet auch die SSO-Session; das Access Token gilt bis zu seinem Ablauf.](abb-1-zustaende.png)

Ein Logout nur in Spring Security beendet die BFF-Session, sonst nichts. Das BFF löscht dabei das
Cookie `SESSION`. Das Cookie `KEYCLOAK_IDENTITY` kann das BFF nicht löschen, denn es gehört zur
Adresse von Keycloak. Auch die SSO-Session auf dem Keycloak-Server bleibt gültig. Das ist der halbe
Logout aus dem Titel.

Genau davon profitiert Bob. Sein Browser hat kein Cookie `SESSION` mehr. Das BFF leitet ihn deshalb
zur Login-Seite von Keycloak weiter. Dabei sendet der Browser das Cookie `KEYCLOAK_IDENTITY` von Alice
mit.

Keycloak findet damit Alices SSO-Session und fragt kein Passwort ab. Keycloak schickt den
Browser mit einem Code für Alice zurück zum BFF. Das BFF legt eine neue Session für Alice an, und
Bob arbeitet unter ihrem Namen.

Die SSO-Session braucht deshalb einen eigenen Schritt. OpenID Connect
nennt ihn *RP-Initiated Logout*. RP steht für Relying Party, also die Anwendung, welche sich auf den
Login von Keycloak verlässt.

Das RP-initiierte Logout beendet die SSO-Session für alle Anwendungen, bei welchen sich Alice über
Keycloak angemeldet hat. Das überrascht manche. Aus Sicht der Sicherheit ist ein vollständiges
Logout über alle Anwendungen aber das gewünschte Standardverhalten. Wer sich an einem geteilten
Rechner abmeldet, will ihn ohne aktive Anmeldung verlassen. Bleibt eine Anwendung angemeldet, kann die nächste Person
dort als Alice weiterarbeiten.

Unterstützt eine andere Anwendung Back-Channel-Logout, endet ihre Session sofort. Sonst läuft sie
weiter, bis sie abläuft.

Das Access Token beim Notendienst beendet kein Logout. Der Notendienst erfährt vom Logout nichts.
Für ihn gilt das Token bis zu seinem Ablauf, im Standard von Keycloak höchstens fünf Minuten. Eine
kurze Lebensdauer hält dieses Fenster klein. Introspection oder eine Sperrliste schliessen es ganz.
Dafür fragt der Notendienst dann bei jeder Anfrage bei Keycloak nach.

## Der Ablauf eines vollständigen Logouts

![Ablauf des RP-initiierten Logouts in EduPlanner](abb-2-ablauf.png)

Schritt 1 ist ein `POST` mit CSRF-Token. In Schritt 2 beendet das BFF seine Session und löscht die
gespeicherten Tokens. In Schritt 3 gibt es die Logout-Adresse von Keycloak zurück. In Schritt 4
navigiert der Browser dorthin, mit dem `id_token_hint` in der Adresse. Genau dieser Schritt fehlt in
vielen Anwendungen. In den Schritten 5 bis 7 prüft Keycloak die Rückkehradresse, beendet die
SSO-Session und schickt den Browser zur Anwendung zurück.

Schritt 3 hat eine Besonderheit. Das Frontend meldet sich per JavaScript ab, mit `fetch()` oder mit
Angulars `HttpClient`. Einem `302` zu Keycloak würde dieser Aufruf unsichtbar im Hintergrund folgen.
Das BFF antwortet deshalb mit `204` und gibt die Adresse im Header `X-Logout-Url` zurück. Das
Frontend navigiert dann selbst dorthin.

In der Admin-Konsole von Keycloak ist der Unterschied sichtbar. Vor Schritt 4 zeigt die Seite
«Sessions» die SSO-Session von `alice` für den Client `eduplanner-bff`. Genau diese Session
bleibt nach einem halben Logout bestehen:

![Keycloak-Admin-Konsole, Realm eduplanner, Seite Sessions: eine Session von alice für den Client eduplanner-bff. Diese SSO-Session übersteht ein Logout, welches nur das BFF beendet.](abb-2a-keycloak-vorher.png)

Nach dem RP-initiierten Logout ist sie weg:

![Dieselbe Seite nach dem RP-initiierten Logout: No sessions.](abb-2b-keycloak-nachher.png)

Die Aufnahmen stammen aus Keycloak 26.8.2 mit dem Realm aus dem Code zu diesem Beitrag. Das Skript
`keycloak-sessions.js` im Ordner `blog` erzeugt sie erneut.

## Die Konfiguration in Spring Security 7

Für die Logout-Adresse von Keycloak bringt Spring Security einen fertigen Handler mit: den
`OidcClientInitiatedLogoutSuccessHandler`. Er baut die Adresse aus drei Teilen. Den
`end_session_endpoint` liest er aus den Metadaten der Client-Registrierung. Das ID Token für den
Parameter `id_token_hint` holt er aus dem angemeldeten `OidcUser`. Die Rückkehradresse bildet er aus
einer Vorlage wie `{baseUrl}/`. Das Ergebnis sieht so aus:

```text
https://sso.example.com/realms/eduplanner/protocol/openid-connect/logout
  ?id_token_hint=eyJhbGciOiJSUzI1NiJ9...
  &post_logout_redirect_uri=https://app.example.com/
```

Mit einem `id_token_hint` beendet Keycloak die Session ohne Rückfrage und leitet sofort zurück. Der
Preis dafür: Das ID Token steht in einer Browser-URL. Damit landet es im Verlauf sowie in Proxy- und
Server-Logs.

> **Aktuell: Sicherheitslücke am Logout-Endpunkt**
>
> Keycloak hat im November 2026 die Lücke
> [CVE-2026-107124](https://github.com/keycloak/keycloak/issues/54691) geschlossen. Ihr Titel lautet
> «Session takeover by victim logout with injected id_token_hint», der Schweregrad ist mittel. Die
> Community-Version behebt sie in 26.8.2. Für die Linie 26.6 nennt das Issue 26.6.8, eine Version
> der Red Hat build of Keycloak. Der `id_token_hint` ist also auch eine Angriffsfläche. Aktualisiere
> mindestens auf 26.8.2.

Den Parameter `client_id` sendet Springs Handler nie. Das wird zum Problem, wenn die BFF-Session
schon fehlt, etwa nach einem Inaktivitäts-Timeout. Dann fehlen der `OidcUser` und damit das ID
Token. Der Handler fällt auf `/` zurück. Die Startseite erscheint, und die SSO-Session bei Keycloak
bleibt aktiv. Das ist wieder die Geschichte aus der Einleitung.

Der Code zu diesem Beitrag erweitert den Handler deshalb um einen Zweig für diesen Fall
(gekürzt):

```java
final class KeycloakLogout extends OidcClientInitiatedLogoutSuccessHandler {

  KeycloakLogout(ClientRegistrationRepository registrations) {
    super(registrations);
    this.keycloak = registrations.findByRegistrationId("keycloak");
    if (endSessionEndpoint() == null) {
      LOG.warn("No end_session_endpoint: logout ends only the BFF session");
    }
    setPostLogoutRedirectUri("{baseUrl}/");
    // fetch() kann einer Umleitung zu Keycloak nicht sichtbar folgen:
    setRedirectStrategy((request, response, url) -> {
      response.setHeader("X-Logout-Url", url);
      response.setStatus(HttpStatus.NO_CONTENT.value());
    });
  }

  @Override
  protected String determineTargetUrl(HttpServletRequest request,
      HttpServletResponse response, Authentication authentication) {
    Object endSession = endSessionEndpoint();
    // Dieselbe Bedingung wie Springs Handler: Mit OidcUser sendet er id_token_hint.
    if ((authentication != null && authentication.getPrincipal() instanceof OidcUser)
        || endSession == null) {
      return super.determineTargetUrl(request, response, authentication);
    }
    // Keine Session, kein ID Token: client_id nennt den Client.
    return UriComponentsBuilder.fromUriString(endSession.toString())
        .queryParam("client_id", keycloak.getClientId())
        .queryParam("post_logout_redirect_uri", baseUrl(request) + "/")
        .encode().build().toUriString();
  }
}
```

Die Methode `baseUrl()` liest Schema, Host, Port und Kontextpfad aus der Anfrage, wie Springs
Platzhalter `{baseUrl}`. Fehlt der `end_session_endpoint`, warnt der Handler schon beim Start. Ohne
diese Warnung bliebe Falle 2 unbemerkt.

Die Filterkette setzt den Handler ein (gekürzt):

```java
http
    .oauth2Login(Customizer.withDefaults())
    .csrf(csrf -> csrf.spa())
    .exceptionHandling(exceptions -> exceptions.defaultAuthenticationEntryPointFor(
        new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
        PathPatternRequestMatcher.withDefaults().matcher("/api/**")))
    .logout(logout -> logout
        .logoutSuccessHandler(new KeycloakLogout(registrations)));
```

Ohne Session sieht die Adresse dann so aus:

```text
https://sso.example.com/realms/eduplanner/protocol/openid-connect/logout
  ?client_id=eduplanner-bff
  &post_logout_redirect_uri=https://app.example.com/
```

Keycloak zeigt in diesem Fall seine Bestätigungsseite. Nach dem Klick endet die SSO-Session
trotzdem. Die Rückfrage ist hier richtig. Ohne ID Token kann Keycloak nicht prüfen, ob die Anfrage
von der angemeldeten Person stammt. Die Bestätigung verhindert, dass eine fremde Seite die
SSO-Session beendet.

Die Ursache dieses Falls liegt in den Lebensdauern. Die BFF-Session lebt kürzer als die SSO-Session.
Stimmst du beide aufeinander ab, tritt der Fall seltener auf. Ganz verhindern lässt er sich nicht,
etwa nach einem Neustart ohne geteilten Session-Speicher. Der Zweig mit `client_id` ist deshalb ein
Sicherheitsnetz, keine Behebung der Ursache.

Der Zweig hat eine Voraussetzung. Die Anfrage muss den `CsrfFilter` passieren, obwohl die Session
fehlt. Mit `csrf.spa()` liegt das CSRF-Token in einem Cookie und überlebt die Session. Speichert die
Anwendung das Token dagegen in der Session, endet die Anfrage mit `403`. Der Zweig kommt dann nie
zum Zug.

Im Frontend genügen wenige Zeilen:

```javascript
const response = await fetch('/logout', {
  method: 'POST',
  headers: { 'X-XSRF-TOKEN': xsrfToken() }
});
const url = response.headers.get('X-Logout-Url');
if (!response.ok || !url) {
  // Ein stiller Rückfall auf "/" liesse die SSO-Session leben.
  showError('Abmelden fehlgeschlagen. Bitte erneut versuchen.');
  return;
}
// Top-Level-Navigation: Der Browser sendet die Cookies von Keycloak mit.
window.location.href = url;
```

Fehlt der Header, etwa nach einem `403` oder `500`, zeigt das Frontend einen Fehler. Ein Sprung auf
`/` wäre Falle 2 im Frontend. Läuft das Frontend auf einer anderen Origin als das BFF, muss das BFF
den Header zudem mit `Access-Control-Expose-Headers: X-Logout-Url` freigeben. Sonst kann JavaScript
ihn nicht lesen.

Arbeitet deine Anwendung mit Formularen statt `fetch()`, lässt du die eigene `RedirectStrategy` weg.
Dann antwortet der Handler mit einem gewöhnlichen `302` zu Keycloak.

### Was Spring Security 7 ändert

Der Logout-Handler selbst ist seit Spring Security 5 fast unverändert. Das spricht für die
Haltbarkeit der Lösung: Sie gilt auch für 7.2.0 ohne Änderung.

Neu in Version 7 ist die Umgebung. `csrf.spa()` gibt es seit 7.0. Es setzt das Cookie für das
CSRF-Token und den passenden `CsrfTokenRequestHandler`. Ein zuvor gesetztes eigenes
`CsrfTokenRepository` ersetzt es dabei. Den `AntPathRequestMatcher` gibt es nicht mehr. Pfade
vergleicht jetzt der `PathPatternRequestMatcher`, auch in eigenen Filtern wie in Falle 4.

### Die Alternative: Logout von Server zu Server

Keycloak kennt noch einen zweiten Weg. Das BFF sendet das Refresh Token per `POST` an den
Logout-Endpunkt und authentisiert sich dabei als Client. Keycloak beendet dann die ganze
SSO-Session. Der Browser muss nicht zu Keycloak navigieren, und kein ID Token steht in einer URL.

Ich verwende diesen Weg trotzdem nicht. Keycloak bezeichnet ihn in seiner
[Dokumentation](https://www.keycloak.org/securing-apps/oidc-layers) als nicht standardisiertes
Altformat und rät davon ab. Zudem braucht er das Refresh Token. Ist die BFF-Session schon weg, hilft
er deshalb nicht. Das RP-initiierte Logout ist dagegen ein Standard und funktioniert mit jedem
OpenID-Connect-Provider.

## Was im LogoutFilter passiert

Wie kann der Handler das ID Token lesen, wenn die Session schon ungültig ist? Die Antwort liegt in
der Reihenfolge, in welcher der `LogoutFilter` arbeitet.

![Der LogoutFilter liest die Authentication vor den Handlern und gibt sie danach an den LogoutSuccessHandler](abb-3-logoutfilter.png)

Der Filter liest zuerst die `Authentication` aus dem `SecurityContext`. Danach ruft er die Handler
auf. Eigene Handler aus `addLogoutHandler()` laufen dabei vor dem `SecurityContextLogoutHandler`.
Zuletzt gibt er dieselbe `Authentication` an den `LogoutSuccessHandler`. Dieser kennt den Benutzer
also noch, obwohl die Session schon beendet ist.

Daraus folgt eine nützliche Regel. Ein eigener Handler findet die Session und die Tokens noch vor.
EduPlanner löscht so den gespeicherten Authorized Client, bevor die Session endet (gekürzt):

```java
.logout(logout -> logout
    .addLogoutHandler((request, response, authentication) ->
        authorizedClients.removeAuthorizedClient(
            "keycloak", authentication, request, response))
    .logoutSuccessHandler(...)   // X-Logout-Url, 204
    .deleteCookies("SESSION"))
```

Ob du einen solchen Handler brauchst, hängt vom Speicherort der Tokens ab. EduPlanner speichert sie
in einer eigenen Tabelle. Der Standard von Spring Boot legt sie in eine Map im Speicher, mit
Registration-ID und Benutzernamen als Schlüssel. In beiden Fällen überleben die Tokens das Ende der
Session. In der Map bleiben sie, bis sich dieselbe Person wieder anmeldet oder die Anwendung neu
startet. Nur mit dem `HttpSessionOAuth2AuthorizedClientRepository` entfernt die Invalidierung sie mit.

Der Code zu diesem Beitrag verwendet den Standard und löscht die Tokens deshalb mit einem solchen
Handler.

Spring Session nennt das Cookie `SESSION`, nicht `JSESSIONID`, und lässt es beim Invalidieren selbst
ablaufen. `deleteCookies()` ist nur eine zusätzliche Absicherung.

## Wenn die SSO-Session anderswo endet

Das RP-initiierte Logout deckt nur einen Fall ab: Alice klickt im BFF auf «Abmelden». Die
SSO-Session kann aber auch anderswo enden. Ein Admin meldet Alice über die Admin-API von Keycloak
ab, oder Alice meldet sich in einer anderen Anwendung ab. Dann bleibt die BFF-Session ohne weitere
Massnahme bestehen.

Für diesen Fall gibt es das Back-Channel-Logout. Keycloak ruft das BFF dabei direkt auf, von Server
zu Server, und sendet ein signiertes Logout-Token. Eingeschaltet ist es mit einer Zeile. Mit Spring
Session braucht es etwas mehr. EduPlanner konfiguriert es so (gekürzt):

```java
http.oidcLogout(oidc -> oidc.backChannel(Customizer.withDefaults()));

@Bean
OidcBackChannelLogoutHandler oidcLogoutHandler(OidcSessionRegistry registry) {
  var handler = new OidcBackChannelLogoutHandler(registry);
  handler.setSessionCookieName("SESSION"); // Standard: JSESSIONID
  return handler;
}
```

In Keycloak trägt der Client die Adresse
`https://app.example.com/logout/connect/back-channel/keycloak` als «Backchannel logout URL» ein.
Zusätzlich ist «Backchannel logout session required» eingeschaltet. Dann enthält das Logout-Token
die Session-ID `sid`, und Spring beendet genau diese Session. Ohne `sid` beendet Spring alle
Sessions der Person.

Der Handler findet die betroffenen Sessions über eine Registry. Danach ruft er die Anwendung selbst
mit dem Session-Cookie auf, standardmässig am selben Back-Channel-Endpunkt. Dieser liegt vor dem
`CsrfFilter` und braucht deshalb kein CSRF-Token. Zwei Anpassungen betreffen Spring Session:

1. Der Handler sendet standardmässig das Cookie `JSESSIONID`. Spring Session nennt es `SESSION`.
2. Der Handler sendet die rohe Session-ID. Spring Session kodiert das Cookie aber standardmässig in
   Base64. EduPlanner schaltet das am `DefaultCookieSerializer` von Spring Session ab, mit
   `setUseBase64Encoding(false)`.

Eine dritte Anpassung betrifft den Betrieb mit mehreren Instanzen. Die Registry liegt standardmässig
im Speicher der Instanz, welche den Login verarbeitet hat. Der Aufruf von Keycloak kann aber eine
andere Instanz treffen. EduPlanner speichert die Registry deshalb in der Datenbank.

Der Code zu diesem Beitrag verwendet keine Spring Session. Sein Cookie heisst `JSESSIONID`, und die
Registry liegt im Speicher. Die ersten beiden Anpassungen braucht er deshalb nicht.

Ein Fall bleibt offen. Läuft die SSO-Session nur ab, sendet Keycloak kein Logout-Token. Das zeigen
[Issue #25171](https://github.com/keycloak/keycloak/issues/25171) und eine
[Diskussion](https://github.com/keycloak/keycloak/discussions/44689) vom Dezember 2025. Eine kurze
Lebensdauer der BFF-Session begrenzt diese Lücke. EduPlanner verlangt zum Beispiel spätestens nach
fünf Minuten eine neue Anmeldung bei Keycloak.

Daraus entsteht ein Zielkonflikt. Eine kurze BFF-Session macht das Logout ohne Session häufiger.
Gerade dann braucht es den Zweig mit `client_id`.

## Vier Fallen beim Logout

### Falle 1: Logout per GET

Eine fremde Seite leitet den Browser auf `https://app.example.com/logout` weiter. Bei dieser
Top-Level-Navigation sendet der Browser das Session-Cookie mit, auch mit `SameSite=Lax`. Danach ist
die Person abgemeldet. Dieser Angriff heisst Logout-CSRF. Er stiehlt keine Daten, kann aber einen
Ablauf gezielt stören.

Spring Security schützt dich davor, solange der CSRF-Schutz aktiv ist. Dann reagiert der
`LogoutFilter` nur auf `POST /logout`. Schaltest du den CSRF-Schutz ab, akzeptiert er auch `GET`,
`PUT` und `DELETE`. Das steht in der Javadoc von `LogoutConfigurer.logoutUrl()`.

### Falle 2: Der stille Rückfall

Diese Falle bemerkt niemand im Browser. Fehlt der `end_session_endpoint` in den Metadaten, meldet
der Handler keinen Fehler. Er leitet einfach auf `/` weiter, wie ein gewöhnlicher Logout-Handler.

![Die drei Wege von KeycloakLogout: mit OidcUser id_token_hint, ohne Session client_id, ohne end_session_endpoint ein stiller Rückfall auf /. Je nach RedirectStrategy antwortet das BFF mit 204 und X-Logout-Url oder mit 302.](abb-4-rueckfall.png)

Die Abbildung zeigt alle drei Wege von `KeycloakLogout`. Der rote Weg ist diese Falle.

Mit `issuer-uri` liest Spring Boot den Wert beim Start aus dem Discovery-Dokument. Konfigurierst du
die Endpunkte dagegen einzeln, fehlt er. Der Code zu diesem Beitrag startet ohne Keycloak und trägt den Wert
deshalb selbst ein:

```java
ClientRegistration.withRegistrationId("keycloak")
    // ... client-id, Endpunkte, Scopes
    .providerConfigurationMetadata(
        Map.of("end_session_endpoint", realm + "/protocol/openid-connect/logout"))
    .build();
```

Im Browser sieht der Rückfall korrekt aus: Die Startseite erscheint, und der Benutzer ist lokal
abgemeldet. Mit der eigenen `RedirectStrategy` ist er noch unauffälliger. Das BFF antwortet mit
`204` und `X-Logout-Url: /`, und das Frontend navigiert still zur Startseite. Ein Test muss deshalb
die Zieladresse prüfen, nicht nur den Status.

### Falle 3: Die Rückkehradresse bei Keycloak

Keycloak prüft den Parameter `post_logout_redirect_uri` streng. Er gilt nur zusammen mit
`id_token_hint` oder `client_id`. Fehlen beide, antwortet Keycloak mit `400`. Zudem muss die Adresse
in der Client-Einstellung «Valid post logout redirect URIs» stehen. Sonst kann jemand den
Logout-Endpunkt als offene Weiterleitung auf eine fremde Website missbrauchen.

Bequem ist der Wert `+`. Er übernimmt alle Redirect-URIs des Logins, also auch die Callback-Adressen
des Code-Flows. Auch EduPlanner hatte diesen Wert. Jetzt stehen im Realm-Export nur noch die beiden
Startseiten:

```json
"attributes": {
  "post.logout.redirect.uris": "http://localhost:8080/##http://localhost:4200/"
}
```

Hinter einem Reverse Proxy kommt eine weitere Fehlerquelle dazu. Der Platzhalter `{baseUrl}` stammt
aus der Anfrage, welche das BFF erhält. Ohne Auswertung der Forwarded-Header ist das die interne
Adresse, etwa `http://bff:8080/`. Keycloak kennt diese Adresse nicht und antwortet mit `400`.

Spring Boot wertet die Header mit `server.forward-headers-strategy=native` aus. Vertraue ihnen aber
nur, wenn sie von deinem Proxy stammen. Der Code zu diesem Beitrag prüft beides im `ForwardedHeadersTest`.

### Falle 4: Ein eigener Filter blockiert das Logout

Jeder Logout-Handler hilft nur, wenn die Anfrage den `LogoutFilter` erreicht. EduPlanner hatte hier
einen Fehler. Die Anwendung verlangt spätestens fünf Minuten nach dem Login eine neue Anmeldung. Ein
eigener Filter prüft das bei jeder Anfrage und antwortet nach Ablauf mit `401`. Diese Regel traf
auch `POST /logout`. Der Browser erhielt dann keine Logout-URL, und die SSO-Session bei Keycloak
blieb aktiv.

Der Filter lässt das Logout jetzt durch:

```java
private static final RequestMatcher LOGOUT =
    PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/logout");

@Override
protected boolean shouldNotFilter(HttpServletRequest request) {
  return LOGOUT.matches(request); // POST /logout
}
```

Das Logout beendet die Session selbst. EduPlanner hängt den Filter direkt nach dem
`SecurityContextHolderFilter` ein. Der `CsrfFilter` läuft danach und prüft das Token weiterhin.
Prüfe deshalb jeden eigenen Filter, welcher Anfragen vor dem `LogoutFilter` abweist.

Das ID Token ist in diesem Fall oft schon abgelaufen. Das ist kein Problem. Die Spezifikation
[RP-Initiated Logout](https://openid.net/specs/openid-connect-rpinitiated-1_0.html) empfiehlt dem
Identity Provider, auch ein abgelaufenes ID Token als Hinweis zu akzeptieren. Keycloak 26.8.2 tut
das. Ein Integrationstest von EduPlanner prüft es: Er setzt die Lebensdauer der Tokens im Realm auf
fünf Sekunden, wartet sieben Sekunden und meldet sich dann ab. Keycloak beendet die SSO-Session
trotzdem ohne Rückfrage.

## Wie ein Test das Logout beweist

Im Code zu diesem Beitrag prüft ein Unit-Test mit MockMvc, wohin das BFF den Browser schickt. Bei einem
Fehler nennt die Meldung gleich die Folge (gekürzt):

```java
@Test
void logoutAlsoEndsTheKeycloakSession() throws Exception {
  MockHttpServletResponse response = mockMvc
      .perform(post("/logout").with(LoggedIn.alice(registrations)).with(csrf()))
      .andReturn().getResponse();

  assertThat(response.getHeader("X-Logout-Url"))
      .withFailMessage("Logout ends only the BFF session; "
          + "the next login would succeed without a password.")
      .startsWith(REALM + "/protocol/openid-connect/logout?")
      .contains("post_logout_redirect_uri=", "id_token_hint=");
}
```

Ein zweiter Test prüft den Zweig ohne Session. Er läuft gegen einen echten Tomcat und sendet nur,
was der Browser noch hat: das CSRF-Cookie und den passenden Header (gekürzt):

```java
HttpResponse<Void> response = client.send(
    HttpRequest.newBuilder(URI.create(app + "/logout"))
        .header("Cookie", "XSRF-TOKEN=token-from-the-cookie")
        .header("X-XSRF-TOKEN", "token-from-the-cookie")
        .POST(HttpRequest.BodyPublishers.noBody())
        .build(),
    HttpResponse.BodyHandlers.discarding());

assertThat(response.statusCode()).isEqualTo(204);
assertThat(response.headers().firstValue("X-Logout-Url").orElseThrow())
    .contains("client_id=eduplanner-bff")
    .doesNotContain("id_token_hint");
```

MockMvc eignet sich für diesen Fall nicht. Mit seiner CSRF-Unterstützung antwortete der Test mit
`403`, der echte Server dagegen mit `204`.

Diese Tests beweisen aber nicht, dass Keycloak seine Session wirklich beendet. Dafür startet der
Integrationstest `KeycloakLogoutIT` mit Testcontainers einen echten Keycloak. Er spielt die
Geschichte aus der Einleitung nach (gekürzt):

```java
@Test
void rpInitiatedLogoutEndsTheKeycloakSession() throws Exception {
  Browser browser = new Browser();
  browser.login(LOGIN, "alice", "alice");
  browser.get(APP + "/api/csrf");

  HttpResponse<String> logout = browser.post(APP + "/logout");
  String keycloakLogout =
      logout.headers().firstValue("X-Logout-Url").orElseThrow();
  browser.get(keycloakLogout); // mit id_token_hint: sofort zurück zur App

  HttpResponse<String> nextLogin = browser.get(LOGIN);
  assertThat(nextLogin.body())
      .as("after the logout, the next login needs the password again")
      .contains("name=\"password\"");
}
```

Ein zweiter Test zeigt den halben Logout. Er lässt den Schritt zu Keycloak weg. Danach meldet der
nächste Login Bob ohne Passwort als Alice an.

Ein weiterer Test schickt fremde und nicht registrierte Rückkehradressen an den echten Keycloak. Er
erwartet jedes Mal `400`. So bemerkst du es, wenn jemand den Realm wieder auf `+` stellt.

## Zum Mitnehmen

- Ein Logout beendet die Session der Anwendung und die SSO-Session bei Keycloak.
- Back-Channel-Logout beendet die BFF-Session, wenn die SSO-Session anderswo endet.
- Ein Access Token bei einer API gilt bis `exp`. Halte seine Lebensdauer kurz.
- Lass den CSRF-Schutz an. Dann gibt es kein Logout per `GET`.
- Prüfe den `end_session_endpoint` in deiner Client-Registrierung.
- Sende ohne Session die `client_id`. Springs Handler fällt sonst still auf `/` zurück.
- Speichere das CSRF-Token in einem Cookie. Sonst scheitert das Logout ohne Session mit `403`.
- Zeige im Frontend einen Fehler, wenn die Logout-Adresse fehlt.
- Entferne gespeicherte Tokens selbst, wenn sie nicht in der `HttpSession` liegen.
- Lass `POST /logout` auch mit abgelaufener Session bis zum `LogoutFilter` durch.
- Registriere bei Keycloak nur exakte Rückkehradressen, kein `+` und keine Wildcards.
- Aktualisiere Keycloak mindestens auf 26.8.2.
- Teste die Zieladresse des Logouts und einmal den ganzen Ablauf gegen einen echten Keycloak.

## Mehr davon im Buch

*Spring Security in der Praxis* führt an EduPlanner durch die ganze Sicherheitsarchitektur einer
Spring-Boot-Anwendung. Es beginnt bei der Filterkette und endet beim Betrieb in Produktion.
Dazwischen liegen Authentifizierung, Autorisierung, Browser-Schutz, OAuth2 und OpenID Connect, das
BFF-Muster, Keycloak, SAML und Tests.

Das Buch enthält keine Übungen, sondern Mustercode. Zu den Kapiteln gibt es lauffähige Projekte mit
Tests.

Den Logout kannst du schon heute selbst ausprobieren. Hole den
[Code zu diesem Beitrag](https://github.com/rolfjufer/rolfsblog/tree/main/2026-12-der-halbe-logout)
und starte Keycloak mit `docker compose up -d`. Starte danach die Anwendung mit
`mvn spring-boot:run` und öffne `http://localhost:8081`. Melde dich als `alice` an. Vergleiche dann
den halben Logout mit dem vollständigen Logout.

Sobald das Buch fertig ist, berichte ich hier auf rolfsblog.ch davon.