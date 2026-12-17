package com.paylnk.paylink.mockbillers;

public final class MockBillersMain {

    private MockBillersMain() {
    }

    public static void main(String[] args) throws InterruptedException {
        if (args.length != 1) {
            System.err.println("Usage: MockBillersMain electroco|aquaco|topupnet");
            System.exit(2);
        }
        int port = Integer.parseInt(env("PORT", "9000"));
        MockBillerServer server = switch (args[0]) {
            case "electroco" -> new ElectroCoMockServer(port, System.getenv().getOrDefault("ELECTROCO_SECRET", ElectroCoMockServer.DEFAULT_SECRET));
            case "aquaco" -> new AquaCoMockServer(port,
                    Long.parseLong(env("LATENCY_MIN_MS", "2000")),
                    Long.parseLong(env("LATENCY_MAX_MS", "4000")));
            case "topupnet" -> {
                TopUpNetMockServer s = new TopUpNetMockServer(port, env("CALLBACK_TOKEN", "topupnet-callback-secret"));
                s.behavior().callbackDelayMs = Long.parseLong(env("CALLBACK_DELAY_MS", "5000"));
                yield s;
            }
            default -> throw new IllegalArgumentException("Unknown mock: " + args[0]);
        };
        server.start();
        System.out.println("Mock biller '" + args[0] + "' listening on port " + server.port());
        Thread.currentThread().join();
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}