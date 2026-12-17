package com.paylnk.paylink.mockbillers;

import com.paylnk.paylink.biller.support.MiniJson;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;

public abstract class MockBillerServer implements AutoCloseable {

    public static class Behavior {
        public volatile String mode = "NORMAL";
        public volatile long delayMs = 0;
        public volatile long latencyMinMs = 0;
        public volatile long latencyMaxMs = 0;
        public volatile String refusalCode = null;
        public volatile long callbackDelayMs = 200;
        public volatile String callbackStatus = "success";
        public volatile boolean duplicateCallback = false;
        public volatile boolean sendCallback = true;

        void copyFrom(Behavior other) {
            mode = other.mode;
            delayMs = other.delayMs;
            latencyMinMs = other.latencyMinMs;
            latencyMaxMs = other.latencyMaxMs;
            refusalCode = other.refusalCode;
            callbackDelayMs = other.callbackDelayMs;
            callbackStatus = other.callbackStatus;
            duplicateCallback = other.duplicateCallback;
            sendCallback = other.sendCallback;
        }
    }

    /** An incoming HTTP request. */
    protected record Request(String method, String path, String body, Map<String, String> headers) {
        public String header(String name) {
            return headers.get(name.toLowerCase());
        }
    }

    /** An outgoing HTTP answer. */
    protected record Reply(int status, String contentType, String body) {
        static Reply json(int status, Object value) {
            return new Reply(status, "application/json", MiniJson.write(value));
        }

        static Reply xml(int status, String xml) {
            return new Reply(status, "text/xml; charset=utf-8", xml);
        }
    }

    protected final Behavior behavior = new Behavior();
    private final Behavior defaults = new Behavior();
    protected final Map<String, Object> payments = new ConcurrentHashMap<>();
    private final HttpServer server;
    private final ExecutorService executor = Executors.newCachedThreadPool();

    protected MockBillerServer(int port, Behavior initialDefaults) {
        try {
            this.server = HttpServer.create(new InetSocketAddress(port), 0);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot bind mock biller on port " + port, e);
        }
        if (initialDefaults != null) {
            defaults.copyFrom(initialDefaults);
            behavior.copyFrom(initialDefaults);
        }
        server.setExecutor(executor);
        server.createContext("/", this::dispatch);
    }

    @SuppressWarnings("unchecked")
    public <T extends MockBillerServer> T start() {
        server.start();
        return (T) this;
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public String baseUrl() {
        return "http://localhost:" + port();
    }

    /** Number of distinct payments the mock has recorded (a resend of the same reference counts once). */
    public int paymentCount() {
        return payments.size();
    }

    public Behavior behavior() {
        return behavior;
    }

    /** Resets behaviour to the defaults and forgets every payment. */
    public void reset() {
        behavior.copyFrom(defaults);
        payments.clear();
        onReset();
    }

    protected void onReset() {
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }

    /** Business routes of the concrete biller. */
    protected abstract Reply route(Request request) throws Exception;

    private void dispatch(HttpExchange exchange) throws IOException {
        Reply reply;
        try {
            Request request = readRequest(exchange);
            if (request.path().equals("/health")) {
                reply = new Reply(200, "text/plain", "ok");
            } else if (request.path().startsWith("/__control/")) {
                reply = control(request);
            } else {
                simulateLatency();
                reply = route(request);
            }
        } catch (Exception e) {
            reply = Reply.json(500, Map.of("error", "MOCK_INTERNAL_ERROR", "message", String.valueOf(e)));
        }
        byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", reply.contentType());
        exchange.sendResponseHeaders(reply.status(), bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        }
        exchange.close();
    }

    private Request readRequest(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        Map<String, String> headers = new LinkedHashMap<>();
        exchange.getRequestHeaders().forEach((k, v) -> headers.put(k.toLowerCase(), v.get(0)));
        return new Request(exchange.getRequestMethod(), exchange.getRequestURI().getPath(), body, headers);
    }

    private void simulateLatency() throws InterruptedException {
        long delay = behavior.delayMs;
        if (behavior.latencyMaxMs > 0) {
            delay += ThreadLocalRandom.current().nextLong(behavior.latencyMinMs, behavior.latencyMaxMs + 1);
        }
        if (delay > 0) {
            Thread.sleep(delay);
        }
    }

    private Reply control(Request request) {
        switch (request.path()) {
            case "/__control/reset" -> {
                reset();
                return Reply.json(200, Map.of("status", "reset"));
            }
            case "/__control/state" -> {
                return Reply.json(200, Map.of("payments", payments.size(), "mode", behavior.mode));
            }
            case "/__control/behavior" -> {
                Map<String, Object> in = MiniJson.parseObject(request.body());
                if (in.containsKey("mode")) behavior.mode = MiniJson.string(in, "mode");
                if (in.containsKey("delayMs")) behavior.delayMs = MiniJson.decimal(in, "delayMs").longValue();
                if (in.containsKey("refusalCode")) behavior.refusalCode = MiniJson.string(in, "refusalCode");
                if (in.containsKey("callbackDelayMs"))
                    behavior.callbackDelayMs = MiniJson.decimal(in, "callbackDelayMs").longValue();
                if (in.containsKey("callbackStatus")) behavior.callbackStatus = MiniJson.string(in, "callbackStatus");
                if (in.containsKey("duplicateCallback"))
                    behavior.duplicateCallback = MiniJson.bool(in, "duplicateCallback");
                if (in.containsKey("sendCallback")) behavior.sendCallback = MiniJson.bool(in, "sendCallback");
                return Reply.json(200, Map.of("status", "updated", "mode", behavior.mode));
            }
            default -> {
                return Reply.json(404, Map.of("error", "UNKNOWN_CONTROL_ENDPOINT"));
            }
        }
    }
}