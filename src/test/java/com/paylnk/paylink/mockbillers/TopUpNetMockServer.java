package com.paylnk.paylink.mockbillers;

import com.paylnk.paylink.biller.support.MiniJson;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

public class TopUpNetMockServer extends MockBillerServer {

    private final String callbackToken;
    private final AtomicLong sequence = new AtomicLong(9000);
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2);
    private final HttpClient callbackClient = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    public final List<String> sentCallbacks = new CopyOnWriteArrayList<>();

    public TopUpNetMockServer(int port, String callbackToken) {
        super(port, null);
        this.callbackToken = callbackToken;
    }

    @Override
    protected void onReset() {
        sentCallbacks.clear();
    }

    @Override
    public void close() {
        scheduler.shutdownNow();
        super.close();
    }

    @Override
    @SuppressWarnings("unchecked")
    protected Reply route(Request request) {
        String path = request.path();

        if (path.equals("/api/validate") && request.method().equals("POST")) {
            String msisdn = MiniJson.string(MiniJson.parseObject(request.body()), "msisdn");
            if (msisdn == null || !msisdn.matches("01[0125][0-9]{8}")) {
                return Reply.json(422, Map.of("error", "INVALID_MSISDN", "message", "Not an Egyptian mobile number"));
            }
            String operator = switch (msisdn.substring(0, 3)) {
                case "010" -> "VODAFONE";
                case "011" -> "ETISALAT";
                case "012" -> "ORANGE";
                default -> "WE";
            };
            return Reply.json(200, Map.of("msisdn", msisdn, "operator", operator, "eligible", true));
        }

        if (path.equals("/api/topups") && request.method().equals("POST")) {
            if (behavior.mode.equals("ERROR")) {
                return Reply.json(500, Map.of("error", "INTERNAL_ERROR"));
            }
            Map<String, Object> in = MiniJson.parseObject(request.body());
            String reference = MiniJson.string(in, "reference");
            if (behavior.mode.equals("REFUSE")) {
                return Reply.json(422, Map.of("error", "TOPUP_REJECTED", "message", "Subscriber line is barred"));
            }
            boolean[] firstTime = {false};
            Map<String, Object> stored = (Map<String, Object>) payments.computeIfAbsent(reference, r -> {
                firstTime[0] = true;
                Map<String, Object> p = new LinkedHashMap<>();
                p.put("topup_id", "TU-" + sequence.incrementAndGet());
                p.put("reference", r);
                p.put("status", "PENDING");
                p.put("callback_url", MiniJson.string(in, "callback_url"));
                return p;
            });
            if (firstTime[0] && behavior.sendCallback) {
                scheduleCallback(stored);
            }
            return Reply.json(202, Map.of("status", "ACCEPTED", "topup_id", stored.get("topup_id")));
        }

        if (path.startsWith("/api/topups/") && request.method().equals("GET")) {
            Map<String, Object> stored = (Map<String, Object>) payments.get(path.substring("/api/topups/".length()));
            if (stored == null) {
                return Reply.json(404, Map.of("error", "TOPUP_NOT_FOUND"));
            }
            return Reply.json(200, Map.of("status", stored.get("status"), "topup_id", stored.get("topup_id")));
        }

        return Reply.json(404, Map.of("error", "NOT_FOUND"));
    }

    private void scheduleCallback(Map<String, Object> payment) {
        long delay = behavior.callbackDelayMs;
        boolean success = behavior.callbackStatus.equalsIgnoreCase("success");
        boolean duplicate = behavior.duplicateCallback;
        scheduler.schedule(() -> {
            payment.put("status", success ? "SUCCESS" : "FAILED");
            String callbackUrl = (String) payment.get("callback_url");
            if (callbackUrl == null || callbackUrl.isBlank()) {
                return;
            }
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("topup_id", payment.get("topup_id"));
            body.put("reference", payment.get("reference"));
            body.put("status", success ? "success" : "failed");
            if (!success) {
                body.put("reason", "Operator rejected the top-up");
            }
            sendCallback(callbackUrl, MiniJson.write(body));
            if (duplicate) {
                sendCallback(callbackUrl, MiniJson.write(body));
            }
        }, delay, TimeUnit.MILLISECONDS);
    }

    private void sendCallback(String url, String body) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .header("Content-Type", "application/json")
                    .header("X-Callback-Token", callbackToken)
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            callbackClient.send(req, HttpResponse.BodyHandlers.discarding());
            sentCallbacks.add(body);
        } catch (Exception e) {
            System.err.println("TopUpNet mock: callback to " + url + " failed: " + e);
        }
    }
}