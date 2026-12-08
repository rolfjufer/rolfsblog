package ch.rolfsblog.logout;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Behaves like a browser on a shared computer: one cookie jar per host and port, redirects, and
 * Keycloak's forms. Alice and Bob use the same instance one after the other.
 *
 * <p>The JDK's {@code CookieManager} would withhold Keycloak's {@code Secure} cookies on
 * {@code http://localhost}, which browsers treat as trustworthy. This class therefore keeps its
 * own cookie jar.
 */
final class Browser {

    private static final Pattern FORM_ACTION = Pattern.compile("<form[^>]*action=\"([^\"]+)\"");
    private static final Pattern INPUT = Pattern.compile("<input([^>]*)>");

    private final HttpClient client = HttpClient.newHttpClient();
    private final Map<String, Map<String, String>> cookies = new HashMap<>();

    /**
     * Navigates to an address and follows all redirects.
     *
     * @param url the address
     * @return the last response
     */
    HttpResponse<String> get(String url) throws IOException, InterruptedException {
        return follow(HttpRequest.newBuilder(URI.create(url)).GET());
    }

    /**
     * Starts the login at the application and fills in Keycloak's login form.
     *
     * @param loginUrl the address which starts the login
     * @param username the user name
     * @param password the password
     * @return the last response, usually a page of the application
     */
    HttpResponse<String> login(String loginUrl, String username, String password)
            throws IOException, InterruptedException {
        HttpResponse<String> form = get(loginUrl);
        Matcher action = FORM_ACTION.matcher(form.body());
        if (!action.find()) {
            throw new AssertionError("No login form at " + form.uri() + ": " + form.statusCode());
        }
        String body = "username=" + encode(username) + "&password=" + encode(password);
        return follow(HttpRequest.newBuilder(URI.create(unescape(action.group(1))))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body)));
    }

    /**
     * Sends a {@code fetch()} with the CSRF header, as the front end does.
     *
     * @param url the address
     * @return the response, without following redirects
     */
    HttpResponse<String> post(String url) throws IOException, InterruptedException {
        return follow(HttpRequest.newBuilder(URI.create(url))
                .header("X-XSRF-TOKEN", cookiesFor(url).getOrDefault("XSRF-TOKEN", ""))
                .POST(HttpRequest.BodyPublishers.noBody()));
    }

    /**
     * Submits the first form of a page with its hidden fields and its submit button, such as
     * Keycloak's logout confirmation.
     *
     * @param page the page with the form
     * @return the last response
     */
    HttpResponse<String> submit(HttpResponse<String> page) throws IOException, InterruptedException {
        Matcher action = FORM_ACTION.matcher(page.body());
        if (!action.find()) {
            throw new AssertionError("No form at " + page.uri());
        }
        List<String> fields = new ArrayList<>();
        Matcher input = INPUT.matcher(page.body());
        while (input.find()) {
            String attributes = input.group(1);
            Optional<String> type = attribute(attributes, "type");
            Optional<String> name = attribute(attributes, "name");
            if (name.isPresent() && type.isPresent()
                    && (type.get().equals("hidden") || type.get().equals("submit"))) {
                fields.add(encode(name.get()) + "=" + encode(attribute(attributes, "value").orElse("")));
            }
        }
        return follow(HttpRequest.newBuilder(page.uri().resolve(unescape(action.group(1))))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(String.join("&", fields))));
    }

    /**
     * Deletes a cookie, for example the session cookie after an idle timeout.
     *
     * @param url an address of the host
     * @param name the name of the cookie
     */
    void forget(String url, String name) {
        cookies.getOrDefault(URI.create(url).getAuthority(), new HashMap<>()).remove(name);
    }

    /**
     * Returns the cookies which the browser holds for a host.
     *
     * @param url an address of the host
     * @return the cookies by name
     */
    Map<String, String> cookiesFor(String url) {
        return cookies.getOrDefault(URI.create(url).getAuthority(), Map.of());
    }

    private HttpResponse<String> follow(HttpRequest.Builder request) throws IOException, InterruptedException {
        HttpRequest.Builder next = request;
        for (int hop = 0; hop < 10; hop++) {
            URI uri = next.build().uri();
            Map<String, String> jar = cookies.computeIfAbsent(uri.getAuthority(), key -> new HashMap<>());
            if (!jar.isEmpty()) {
                next.setHeader("Cookie", jar.entrySet().stream()
                        .map(cookie -> cookie.getKey() + "=" + cookie.getValue())
                        .collect(Collectors.joining("; ")));
            }
            HttpResponse<String> response = client.send(next.build(), HttpResponse.BodyHandlers.ofString());
            response.headers().allValues("Set-Cookie").forEach(header -> store(jar, header));
            Optional<String> location = response.headers().firstValue("Location");
            if (response.statusCode() / 100 != 3 || location.isEmpty()) {
                return response;
            }
            next = HttpRequest.newBuilder(response.uri().resolve(location.get())).GET();
        }
        throw new AssertionError("Too many redirects");
    }

    private static void store(Map<String, String> jar, String header) {
        String first = header.split(";", 2)[0];
        int equals = first.indexOf('=');
        String name = first.substring(0, equals);
        String lower = header.toLowerCase(Locale.ROOT);
        if (lower.contains("max-age=0") || lower.contains("expires=thu, 01 jan 1970")) {
            jar.remove(name);
        } else {
            jar.put(name, first.substring(equals + 1));
        }
    }

    private static Optional<String> attribute(String attributes, String name) {
        Matcher matcher = Pattern.compile("\\b" + name + "=\"([^\"]*)\"").matcher(attributes);
        return matcher.find() ? Optional.of(unescape(matcher.group(1))) : Optional.empty();
    }

    private static String unescape(String html) {
        return html.replace("&amp;", "&");
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
