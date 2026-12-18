package edu.lab.food;

import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@CrossOrigin(origins = "*")
public class MenuController {
  private final JdbcTemplate jdbcTemplate;
  private volatile boolean tableInitialized = false;

  private final List<Map<String, Object>> menu = new CopyOnWriteArrayList<>(List.of(
    Map.of("id", 1, "name", "Margherita Pizza", "price", 249),
    Map.of("id", 2, "name", "Veg Burger", "price", 129),
    Map.of("id", 3, "name", "Pasta Alfredo", "price", 199)));

  public MenuController(JdbcTemplate jdbcTemplate) {
    this.jdbcTemplate = jdbcTemplate;
  }

  private void ensureOrdersTable() {
    if (!tableInitialized) {
      jdbcTemplate.execute(
        "CREATE TABLE IF NOT EXISTS demo_orders ("
          + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
          + "order_id VARCHAR(64) NOT NULL, "
          + "items_summary VARCHAR(512) NOT NULL, "
          + "created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
      tableInitialized = true;
    }
  }

  @GetMapping("/menu")
  public List<Map<String, Object>> menu(@RequestParam(required = false) Long delayMs)
      throws InterruptedException {
    // Optional bounded delay parameter for controlled latency alert testing
    if (delayMs != null && delayMs > 0) {
      Thread.sleep(Math.min(delayMs, 10000L));
    }
    return menu;
  }

  @PostMapping("/orders")
  public Map<String, Object> order(@RequestBody Map<String, Object> body) {
    String orderId = "FOOD-" + System.currentTimeMillis();
    Object items = body.getOrDefault("items", List.of());
    try {
      ensureOrdersTable();
      jdbcTemplate.update(
        "INSERT INTO demo_orders (order_id, items_summary) VALUES (?, ?)",
        orderId,
        String.valueOf(items));
    } catch (Exception ignored) {
      // Allow demo order response even if DB is temporarily unavailable
    }
    return Map.of("message", "Demo order received", "orderId", orderId, "items", items);
  }

  @GetMapping("/orders")
  public List<Map<String, Object>> listOrders() {
    ensureOrdersTable();
    return jdbcTemplate.queryForList(
      "SELECT id, order_id, items_summary, created_at FROM demo_orders ORDER BY id DESC LIMIT 20");
  }

  @GetMapping("/health")
  public Map<String, String> health() {
    return Map.of("status", "ok");
  }
}

@RestController
class HealthController {
  @GetMapping("/health")
  public Map<String, String> health() {
    return Map.of("status", "ok");
  }
}
