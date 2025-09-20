package com.Health;

import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

    class HealthCheckServer {

        public static final String ENDPOINT_ONE   = "https://prod.npontu.io/endpoint_1/health_check";
        public static final String ENDPOINT_TWO   = "https://prod.npontu.io/endpoint_2/health_check";
        public static final String ENDPOINT_THREE = "https://prod.npontu.io/endpoint_3/health_check";

        // thread-safe booleans
        private static final AtomicBoolean endpointOneStatus   = new AtomicBoolean(false);
        private static final AtomicBoolean endpointTwoStatus   = new AtomicBoolean(false);
        private static final AtomicBoolean endpointThreeStatus = new AtomicBoolean(false);

        // last checked timestamps (simple volatile strings for visibility)
        private static volatile String endpointOneLastChecked   = "never";
        private static volatile String endpointTwoLastChecked   = "never";
        private static volatile String endpointThreeLastChecked = "never";

        private static String nowIso() {
            return DateTimeFormatter.ISO_INSTANT.format( Instant.now());
        }

        private static boolean checkStatus(String url) {
            HttpURLConnection connection = null;
            try {
                URL endpointUrl = new URL(url);
                connection = (HttpURLConnection) endpointUrl.openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(10_000);
                connection.setReadTimeout(10_000);
                int code = connection.getResponseCode();
                return code >= 200 && code < 300;
            } catch (IOException e) {
                // any error => treat as down
                return false;
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        }

        public static void main(String[] args) throws Exception {
            // initial quick check
            endpointOneStatus.set(checkStatus(ENDPOINT_ONE));
            endpointOneLastChecked = nowIso();
            endpointTwoStatus.set(checkStatus(ENDPOINT_TWO));
            endpointTwoLastChecked = nowIso();
            endpointThreeStatus.set(checkStatus(ENDPOINT_THREE));
            endpointThreeLastChecked = nowIso();

            // background checker thread (daemon so JVM can exit cleanly)
            Thread checker = new Thread(() -> {
                while (!Thread.currentThread().isInterrupted()) {
                    try {
                        boolean s1 = checkStatus(ENDPOINT_ONE);
                        endpointOneStatus.set(s1);
                        endpointOneLastChecked = nowIso();

                        boolean s2 = checkStatus(ENDPOINT_TWO);
                        endpointTwoStatus.set(s2);
                        endpointTwoLastChecked = nowIso();

                        boolean s3 = checkStatus(ENDPOINT_THREE);
                        endpointThreeStatus.set(s3);
                        endpointThreeLastChecked = nowIso();

                        Thread.sleep(10_000); // 10 seconds
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }, "health-checker");
            checker.setDaemon(true);
            checker.start();

            // HTTP server on port 8080
            HttpServer server = HttpServer.create(new InetSocketAddress (8080), 0);
            server.createContext("/health", new HealthHandler());
            server.setExecutor( Executors.newFixedThreadPool(2));
            server.start();

            System.out.println("Health check server started: http://localhost:8080/health");
        }

        static class HealthHandler implements HttpHandler {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                    exchange.sendResponseHeaders(405, -1);
                    return;
                }

                String response = "{\n" +
                        "  \"ENDPOINT_ONE\": "   + endpointOneStatus.get()   + ",\n" +
                        "  \"ENDPOINT_ONE_LAST_CHECKED\": \""   + endpointOneLastChecked   + "\",\n" +
                        "  \"ENDPOINT_TWO\": "   + endpointTwoStatus.get()   + ",\n" +
                        "  \"ENDPOINT_TWO_LAST_CHECKED\": \""   + endpointTwoLastChecked   + "\",\n" +
                        "  \"ENDPOINT_THREE\": " + endpointThreeStatus.get() + ",\n" +
                        "  \"ENDPOINT_THREE_LAST_CHECKED\": \"" + endpointThreeLastChecked + "\"\n" +
                        "}";

                byte[] bytes = response.getBytes( StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
                exchange.sendResponseHeaders(200, bytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(bytes);
                }
            }
        }
    }


