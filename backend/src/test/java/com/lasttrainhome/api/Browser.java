package com.lasttrainhome.api;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Calls the API over HTTP as a browser would, with its own cookies and a CSRF token. */
final class Browser {

    record Reply(int status, HttpResponse<String> response, JsonNode body) {

        String code() {
            return body.path("code").asString("");
        }

        long revision() {
            return body.path("revision").asLong();
        }
    }

    private static final JsonMapper JSON = new JsonMapper();

    private final CookieManager cookies = new CookieManager();
    private final HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).build();
    private final String address;

    Browser(int port) {
        address = "http://localhost:" + port;
    }

    CookieManager cookies() {
        return cookies;
    }

    /** The value of the credential cookie, which a script in a real browser could not read. */
    String credential() {
        return cookie("group_access");
    }

    String csrfToken() {
        get("/api/csrf");
        return cookie("XSRF-TOKEN");
    }

    private String cookie(String name) {
        return cookies.getCookieStore().getCookies().stream().filter(cookie -> cookie.getName().equals(name))
                .map(HttpCookie::getValue).findFirst().orElse(null);
    }

    Reply get(String path) {
        return send("GET", path, null, Map.of());
    }

    Reply post(String path, Object body) {
        return change("POST", path, body, Map.of());
    }

    /** Sends a change that must be based on the given revision. */
    Reply change(String method, String path, Object body, long revision) {
        return change(method, path, body, Map.of("If-Match", "\"" + revision + "\""));
    }

    Reply change(String method, String path, Object body, Map<String, String> headers) {
        Map<String, String> all = new HashMap<>(headers);
        all.put("X-XSRF-TOKEN", csrfToken());
        return send(method, path, body, all);
    }

    Reply send(String method, String path, Object body, Map<String, String> headers) {
        String content = body == null ? "" : body instanceof String text ? text : JSON.writeValueAsString(body);
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(address + path))
                .method(method, HttpRequest.BodyPublishers.ofString(content)).header("Content-Type", "application/json");
        headers.forEach(request::header);
        try {
            HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
            boolean json = response.headers().firstValue("Content-Type").orElse("").contains("json");
            return new Reply(response.statusCode(), response,
                    json ? JSON.readTree(response.body()) : JSON.createObjectNode());
        } catch (IOException problem) {
            throw new UncheckedIOException(problem);
        } catch (InterruptedException stopped) {
            throw new IllegalStateException(stopped);
        }
    }
}
