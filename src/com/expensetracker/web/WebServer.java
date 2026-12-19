package com.expensetracker.web;

import com.expensetracker.model.Expense;
import com.expensetracker.model.Income;
import com.expensetracker.model.Transaction;
import com.expensetracker.service.TransactionManager;
import com.expensetracker.util.FileHandler;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Lightweight web server using Java's built-in com.sun.net.httpserver.HttpServer.
 * Reuses the exact TransactionManager and FileHandler (transactions.csv) with
 * zero external frameworks or libraries.
 *
 * Run: java -cp out com.expensetracker.web.WebServer [port]
 */
public class WebServer {
    private static final int DEFAULT_PORT = 8080;
    private static final int MAX_BODY_BYTES = 64 * 1024;
    private static final String DATA_FILE = "transactions.csv";
    private static final Path WEB_ROOT = Paths.get("web").toAbsolutePath().normalize();

    private static final DateTimeFormatter STRICT_DATE_FORMAT =
            DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter STRICT_MONTH_FORMAT =
            DateTimeFormatter.ofPattern("uuuu-MM").withResolverStyle(ResolverStyle.STRICT);

    private final TransactionManager manager;
    private final Object lock = new Object();

    public WebServer() {
        FileHandler fileHandler = new FileHandler(DATA_FILE);
        this.manager = new TransactionManager(fileHandler);
        int count = manager.loadTransactions();
        System.out.println("Loaded " + count + " transaction(s) from " + DATA_FILE + ".");
    }

    public static void main(String[] args) throws IOException {
        int port = DEFAULT_PORT;
        if (args.length > 0) {
            try {
                port = Integer.parseInt(args[0]);
            } catch (NumberFormatException e) {
                System.err.println("Invalid port '" + args[0] + "'. Using default port " + DEFAULT_PORT + ".");
            }
        }

        WebServer app = new WebServer();
        app.start(port);
    }

    public void start(int port) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);

        server.createContext("/api/transactions", this::handleTransactions);
        server.createContext("/api/summary", this::handleSummary);
        server.createContext("/api/budget", this::handleBudget);
        server.createContext("/api/report", this::handleReport);
        server.createContext("/", this::handleStatic);

        // Null executor uses the server's default single-threaded dispatcher;
        // synchronized(lock) also protects state if an executor is added later.
        server.setExecutor(null);
        server.start();

        System.out.println("Expense Tracker Web UI running at http://localhost:" + port);
        System.out.println("Press Ctrl+C to stop.");
    }

    // -------------------------------------------------------------------------
    // API Handlers
    // -------------------------------------------------------------------------

    private void handleTransactions(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod().toUpperCase(Locale.ROOT);
        String path = exchange.getRequestURI().getPath();

        if ("OPTIONS".equals(method)) {
            sendEmpty(exchange, 204);
            return;
        }

        try {
            // Collection endpoint: /api/transactions
            if ("/api/transactions".equals(path) || "/api/transactions/".equals(path)) {
                if ("GET".equals(method)) {
                    handleListTransactions(exchange);
                } else if ("POST".equals(method)) {
                    handleCreateTransaction(exchange);
                } else {
                    sendJson(exchange, 405, errorJson("Method not allowed."));
                }
                return;
            }

            // Item endpoint: /api/transactions/{id}
            String prefix = "/api/transactions/";
            if (path.startsWith(prefix)) {
                String idPart = path.substring(prefix.length());
                int id;
                try {
                    id = Integer.parseInt(idPart);
                    if (id <= 0) {
                        throw new NumberFormatException("ID must be positive");
                    }
                } catch (NumberFormatException e) {
                    sendJson(exchange, 400, errorJson("Invalid transaction ID."));
                    return;
                }

                if ("GET".equals(method)) {
                    handleGetTransaction(exchange, id);
                } else if ("PUT".equals(method)) {
                    handleUpdateTransaction(exchange, id);
                } else if ("DELETE".equals(method)) {
                    handleDeleteTransaction(exchange, id);
                } else {
                    sendJson(exchange, 405, errorJson("Method not allowed."));
                }
                return;
            }

            sendJson(exchange, 404, errorJson("Endpoint not found."));
        } catch (IllegalArgumentException e) {
            sendJson(exchange, 400, errorJson(e.getMessage()));
        } catch (IOException e) {
            sendJson(exchange, 500, errorJson("Failed to persist data: " + e.getMessage()));
        } catch (Exception e) {
            sendJson(exchange, 500, errorJson("Internal server error."));
        }
    }

    private void handleListTransactions(HttpExchange exchange) throws IOException {
        Map<String, String> query = parseQueryParams(exchange.getRequestURI().getRawQuery());
        String typeFilter = query.getOrDefault("type", "").trim();
        String categoryFilter = query.getOrDefault("category", "").trim();
        String monthFilter = query.getOrDefault("month", "").trim();

        YearMonth parsedMonth = null;
        if (!monthFilter.isEmpty()) {
            try {
                parsedMonth = YearMonth.parse(monthFilter, STRICT_MONTH_FORMAT);
            } catch (DateTimeParseException e) {
                sendJson(exchange, 400, errorJson("Invalid month format. Use YYYY-MM."));
                return;
            }
        }

        if (!typeFilter.isEmpty()
                && !Income.TYPE.equalsIgnoreCase(typeFilter)
                && !Expense.TYPE.equalsIgnoreCase(typeFilter)) {
            sendJson(exchange, 400, errorJson("Invalid type filter. Use INCOME or EXPENSE."));
            return;
        }

        List<Transaction> results;
        synchronized (lock) {
            List<Transaction> all = manager.getAllTransactions();
            results = new ArrayList<>();
            for (Transaction t : all) {
                if (!typeFilter.isEmpty() && !t.getType().equalsIgnoreCase(typeFilter)) {
                    continue;
                }
                if (!categoryFilter.isEmpty()
                        && !t.getCategory().toLowerCase(Locale.ROOT)
                        .contains(categoryFilter.toLowerCase(Locale.ROOT))) {
                    continue;
                }
                if (parsedMonth != null && !YearMonth.from(t.getDate()).equals(parsedMonth)) {
                    continue;
                }
                results.add(t);
            }
        }

        sendJson(exchange, 200, transactionsToJson(results));
    }

    private void handleGetTransaction(HttpExchange exchange, int id) throws IOException {
        Transaction found;
        synchronized (lock) {
            found = manager.findById(id);
        }
        if (found == null) {
            sendJson(exchange, 404, errorJson("Transaction #" + id + " not found."));
            return;
        }
        sendJson(exchange, 200, transactionToJson(found));
    }

    private void handleCreateTransaction(HttpExchange exchange) throws IOException {
        String body = readRequestBody(exchange);
        Map<String, String> payload = parseJsonObject(body);

        String type = requireType(payload.get("type"));
        double amount = requirePositiveAmount(payload.get("amount"));
        String category = requireNonEmpty(payload.get("category"), "Category");
        LocalDate date = requireDate(payload.get("date"));
        String note = payload.getOrDefault("note", "");

        Transaction created;
        synchronized (lock) {
            if (Income.TYPE.equals(type)) {
                created = manager.addIncome(amount, category, date, note);
            } else {
                created = manager.addExpense(amount, category, date, note);
            }
        }

        sendJson(exchange, 201, transactionToJson(created));
    }

    private void handleUpdateTransaction(HttpExchange exchange, int id) throws IOException {
        String body = readRequestBody(exchange);
        Map<String, String> payload = parseJsonObject(body);

        String type = requireType(payload.get("type"));
        double amount = requirePositiveAmount(payload.get("amount"));
        String category = requireNonEmpty(payload.get("category"), "Category");
        LocalDate date = requireDate(payload.get("date"));
        String note = payload.getOrDefault("note", "");

        Transaction updated;
        synchronized (lock) {
            updated = manager.editTransaction(id, type, amount, category, date, note);
        }

        if (updated == null) {
            sendJson(exchange, 404, errorJson("Transaction #" + id + " not found."));
            return;
        }

        sendJson(exchange, 200, transactionToJson(updated));
    }

    private void handleDeleteTransaction(HttpExchange exchange, int id) throws IOException {
        boolean deleted;
        synchronized (lock) {
            deleted = manager.deleteTransaction(id);
        }

        if (!deleted) {
            sendJson(exchange, 404, errorJson("Transaction #" + id + " not found."));
            return;
        }

        sendJson(exchange, 200, "{\"deleted\":true,\"id\":" + id + "}");
    }

    private void handleSummary(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, errorJson("Method not allowed."));
            return;
        }

        double totalIncome;
        double totalExpenses;
        double netBalance;
        int count;

        synchronized (lock) {
            totalIncome = manager.getTotalIncome();
            totalExpenses = manager.getTotalExpenses();
            netBalance = manager.getNetBalance();
            count = manager.getAllTransactions().size();
        }

        String json = String.format(Locale.US,
                "{\"totalIncome\":%.2f,\"totalExpenses\":%.2f,\"netBalance\":%.2f,\"count\":%d}",
                totalIncome, totalExpenses, netBalance, count);
        sendJson(exchange, 200, json);
    }

    private void handleBudget(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod().toUpperCase(Locale.ROOT);
        if ("OPTIONS".equals(method)) {
            sendEmpty(exchange, 204);
            return;
        }

        try {
            if ("GET".equals(method)) {
                Map<String, String> query = parseQueryParams(exchange.getRequestURI().getRawQuery());
                YearMonth month = parseOptionalMonth(query.get("month"));
                sendJson(exchange, 200, budgetToJson(month));
            } else if ("PUT".equals(method) || "POST".equals(method)) {
                String body = readRequestBody(exchange);
                Map<String, String> payload = parseJsonObject(body);
                YearMonth month = parseOptionalMonth(payload.get("month"));
                double limit = requirePositiveAmount(payload.get("limit"));
                synchronized (lock) {
                    manager.setMonthlyBudget(month, limit);
                }
                sendJson(exchange, 200, budgetToJson(month));
            } else if ("DELETE".equals(method)) {
                Map<String, String> query = parseQueryParams(exchange.getRequestURI().getRawQuery());
                YearMonth month = parseOptionalMonth(query.get("month"));
                synchronized (lock) {
                    manager.clearMonthlyBudget(month);
                }
                sendJson(exchange, 200, budgetToJson(month));
            } else {
                sendJson(exchange, 405, errorJson("Method not allowed."));
            }
        } catch (IllegalArgumentException e) {
            sendJson(exchange, 400, errorJson(e.getMessage()));
        } catch (IOException e) {
            sendJson(exchange, 500, errorJson("Failed to persist budget: " + e.getMessage()));
        }
    }

    private void handleReport(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, errorJson("Method not allowed."));
            return;
        }

        try {
            Map<String, String> query = parseQueryParams(exchange.getRequestURI().getRawQuery());
            YearMonth month = parseOptionalMonth(query.get("month"));
            String fileName = "report-" + month + ".txt";
            String report;
            synchronized (lock) {
                report = manager.generateMonthlyReport(month);
                manager.exportMonthlyReport(month, fileName);
            }

            byte[] bytes = report.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=UTF-8");
            exchange.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"" + fileName + "\"");
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        } catch (IllegalArgumentException e) {
            sendJson(exchange, 400, errorJson(e.getMessage()));
        } catch (IOException e) {
            sendJson(exchange, 500, errorJson("Failed to export report: " + e.getMessage()));
        }
    }

    private String budgetToJson(YearMonth month) {
        Double limit;
        double expenses;
        double income;
        double usagePercent;
        String status;
        String alert;

        synchronized (lock) {
            limit = manager.getMonthlyBudget(month);
            expenses = manager.getMonthlyExpenses(month);
            income = manager.getMonthlyIncome(month);
            usagePercent = manager.getBudgetUsagePercent(month);
            status = manager.getBudgetStatus(month);
            alert = manager.getBudgetAlert(month);
        }

        String limitJson = (limit == null) ? "null" : String.format(Locale.US, "%.2f", limit);
        String alertJson = (alert == null) ? "null" : jsonString(alert);

        return String.format(Locale.US,
                "{\"month\":%s,\"limit\":%s,\"income\":%.2f,\"expenses\":%.2f,\"usagePercent\":%.1f,\"status\":%s,\"alert\":%s}",
                jsonString(month.format(STRICT_MONTH_FORMAT)),
                limitJson,
                income,
                expenses,
                usagePercent,
                jsonString(status),
                alertJson);
    }

    private YearMonth parseOptionalMonth(String value) {
        if (value == null || value.trim().isEmpty()) {
            return YearMonth.now();
        }
        try {
            return YearMonth.parse(value.trim(), STRICT_MONTH_FORMAT);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Invalid month format. Use YYYY-MM.");
        }
    }

    // -------------------------------------------------------------------------
    // Static File Handler
    // -------------------------------------------------------------------------

    private void handleStatic(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())
                && !"HEAD".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, errorJson("Method not allowed."));
            return;
        }

        String requestPath = exchange.getRequestURI().getPath();
        if ("/".equals(requestPath) || requestPath.isEmpty()) {
            requestPath = "/index.html";
        }

        Path target = WEB_ROOT.resolve(requestPath.substring(1)).normalize();
        // Prevent path traversal outside web/
        if (!target.startsWith(WEB_ROOT) || !Files.isRegularFile(target)) {
            sendJson(exchange, 404, errorJson("Resource not found."));
            return;
        }

        byte[] content = Files.readAllBytes(target);
        exchange.getResponseHeaders().set("Content-Type", getContentType(target.toString()));
        exchange.getResponseHeaders().set("Cache-Control", "no-store");

        if ("HEAD".equalsIgnoreCase(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
            return;
        }

        exchange.sendResponseHeaders(200, content.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(content);
        }
    }

    private String getContentType(String filename) {
        String lower = filename.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".html")) return "text/html; charset=UTF-8";
        if (lower.endsWith(".css")) return "text/css; charset=UTF-8";
        if (lower.endsWith(".js")) return "application/javascript; charset=UTF-8";
        if (lower.endsWith(".svg")) return "image/svg+xml";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".json")) return "application/json; charset=UTF-8";
        return "application/octet-stream";
    }

    // -------------------------------------------------------------------------
    // Validation Helpers
    // -------------------------------------------------------------------------

    private String requireType(String value) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("Type is required (INCOME or EXPENSE).");
        }
        String upper = value.trim().toUpperCase(Locale.ROOT);
        if (!Income.TYPE.equals(upper) && !Expense.TYPE.equals(upper)) {
            throw new IllegalArgumentException("Type must be INCOME or EXPENSE.");
        }
        return upper;
    }

    private double requirePositiveAmount(String value) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("Amount is required.");
        }
        try {
            double amount = Double.parseDouble(value.trim());
            if (!Double.isFinite(amount) || amount <= 0) {
                throw new IllegalArgumentException("Amount must be greater than zero.");
            }
            return amount;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Amount must be a valid number.");
        }
    }

    private String requireNonEmpty(String value, String fieldName) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(fieldName + " cannot be empty.");
        }
        return value.trim();
    }

    private LocalDate requireDate(String value) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("Date is required (YYYY-MM-DD).");
        }
        try {
            return LocalDate.parse(value.trim(), STRICT_DATE_FORMAT);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Invalid date. Use YYYY-MM-DD.");
        }
    }

    // -------------------------------------------------------------------------
    // HTTP & JSON Helpers (Zero External Dependencies)
    // -------------------------------------------------------------------------

    private String readRequestBody(HttpExchange exchange) throws IOException {
        try (InputStream is = exchange.getRequestBody();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int total = 0;
            int read;
            while ((read = is.read(buffer)) != -1) {
                total += read;
                if (total > MAX_BODY_BYTES) {
                    throw new IllegalArgumentException("Request body too large.");
                }
                out.write(buffer, 0, read);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }

    private void sendJson(HttpExchange exchange, int statusCode, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(statusCode, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private void sendEmpty(HttpExchange exchange, int statusCode) throws IOException {
        exchange.sendResponseHeaders(statusCode, -1);
        exchange.close();
    }

    private String errorJson(String message) {
        return "{\"error\":" + jsonString(message) + "}";
    }

    private String transactionToJson(Transaction t) {
        return String.format(Locale.US,
                "{\"id\":%d,\"type\":%s,\"amount\":%.2f,\"category\":%s,\"date\":%s,\"note\":%s}",
                t.getId(),
                jsonString(t.getType()),
                t.getAmount(),
                jsonString(t.getCategory()),
                jsonString(t.getDate().format(STRICT_DATE_FORMAT)),
                jsonString(t.getNote()));
    }

    private String transactionsToJson(List<Transaction> list) {
        StringBuilder sb = new StringBuilder();
        sb.append('[');
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(transactionToJson(list.get(i)));
        }
        sb.append(']');
        return sb.toString();
    }

    private String jsonString(String value) {
        if (value == null) return "\"\"";
        StringBuilder sb = new StringBuilder();
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format(Locale.US, "\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
        return sb.toString();
    }

    private Map<String, String> parseQueryParams(String rawQuery) {
        Map<String, String> params = new LinkedHashMap<>();
        if (rawQuery == null || rawQuery.isEmpty()) {
            return params;
        }
        for (String pair : rawQuery.split("&")) {
            if (pair.isEmpty()) continue;
            int idx = pair.indexOf('=');
            String key = (idx >= 0) ? pair.substring(0, idx) : pair;
            String value = (idx >= 0) ? pair.substring(idx + 1) : "";
            params.put(urlDecode(key), urlDecode(value));
        }
        return params;
    }

    private String urlDecode(String s) {
        try {
            return URLDecoder.decode(s, StandardCharsets.UTF_8.name());
        } catch (Exception e) {
            return s;
        }
    }

    /**
     * Parses a flat JSON object (string, number, boolean, or null values)
     * into a Map<String, String> without external libraries.
     */
    private Map<String, String> parseJsonObject(String json) {
        if (json == null) {
            throw new IllegalArgumentException("Empty JSON body.");
        }
        JsonParser parser = new JsonParser(json);
        return parser.parseObject();
    }

    private static class JsonParser {
        private final String input;
        private int pos;

        JsonParser(String input) {
            this.input = input;
            this.pos = 0;
        }

        Map<String, String> parseObject() {
            Map<String, String> map = new LinkedHashMap<>();
            skipWhitespace();
            expect('{');
            skipWhitespace();

            if (peek() == '}') {
                pos++;
                return map;
            }

            while (true) {
                skipWhitespace();
                String key = parseString();
                skipWhitespace();
                expect(':');
                skipWhitespace();
                String value = parseValue();
                map.put(key, value);
                skipWhitespace();

                char next = peek();
                if (next == ',') {
                    pos++;
                } else if (next == '}') {
                    pos++;
                    break;
                } else {
                    throw new IllegalArgumentException("Invalid JSON syntax.");
                }
            }

            skipWhitespace();
            if (pos != input.length()) {
                throw new IllegalArgumentException("Unexpected trailing content in JSON.");
            }
            return map;
        }

        private String parseValue() {
            char ch = peek();
            if (ch == '"') {
                return parseString();
            }
            if (ch == 'n' && input.startsWith("null", pos)) {
                pos += 4;
                return null;
            }
            if (ch == 't' && input.startsWith("true", pos)) {
                pos += 4;
                return "true";
            }
            if (ch == 'f' && input.startsWith("false", pos)) {
                pos += 5;
                return "false";
            }
            // Parse number token
            int start = pos;
            while (pos < input.length()) {
                char c = input.charAt(pos);
                if (c == ',' || c == '}' || Character.isWhitespace(c)) {
                    break;
                }
                pos++;
            }
            String token = input.substring(start, pos).trim();
            if (token.isEmpty()) {
                throw new IllegalArgumentException("Missing JSON value.");
            }
            return token;
        }

        private String parseString() {
            expect('"');
            StringBuilder sb = new StringBuilder();
            while (pos < input.length()) {
                char ch = input.charAt(pos++);
                if (ch == '"') {
                    return sb.toString();
                }
                if (ch == '\\') {
                    if (pos >= input.length()) {
                        throw new IllegalArgumentException("Unterminated escape sequence in JSON.");
                    }
                    char esc = input.charAt(pos++);
                    switch (esc) {
                        case '"': sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        case '/': sb.append('/'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'u':
                            if (pos + 4 > input.length()) {
                                throw new IllegalArgumentException("Invalid unicode escape in JSON.");
                            }
                            String hex = input.substring(pos, pos + 4);
                            try {
                                sb.append((char) Integer.parseInt(hex, 16));
                            } catch (NumberFormatException e) {
                                throw new IllegalArgumentException("Invalid unicode escape in JSON.");
                            }
                            pos += 4;
                            break;
                        default:
                            throw new IllegalArgumentException("Invalid escape character in JSON.");
                    }
                } else {
                    sb.append(ch);
                }
            }
            throw new IllegalArgumentException("Unterminated string in JSON.");
        }

        private void skipWhitespace() {
            while (pos < input.length() && Character.isWhitespace(input.charAt(pos))) {
                pos++;
            }
        }

        private char peek() {
            if (pos >= input.length()) {
                throw new IllegalArgumentException("Unexpected end of JSON input.");
            }
            return input.charAt(pos);
        }

        private void expect(char expected) {
            if (peek() != expected) {
                throw new IllegalArgumentException("Expected '" + expected + "' in JSON.");
            }
            pos++;
        }
    }
}
