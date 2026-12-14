package course;

import java.util.*;

/** Small, explicitly in-memory first stage. Money is in minor units. */
public final class Shop implements OrderStore {
    public record Order(String id, int quantity, long total, String status, String paymentId) {}
    public record Event(String id, String orderId, String type) {}
    private final Map<String, Order> orders = new LinkedHashMap<>();
    private final Map<String, String> requests = new HashMap<>();
    private final Set<String> applied = new HashSet<>();
    private final List<Event> events = new ArrayList<>();
    private int stock;
    private final String defect;
    public Shop(int stock) { this(stock, "none"); }
    public Shop(int stock, String defect) {
        if (stock < 0) throw new IllegalArgumentException("negative stock");
        this.stock = stock; this.defect = defect;
    }
    public synchronized Order create(String key, int quantity) {
        if (key == null || key.isBlank() || key.length() > 100) throw new IllegalArgumentException("invalid key");
        if (quantity <= 0 || quantity > 100) throw new IllegalArgumentException("quantity must be 1..100");
        String old = requests.get(key);
        if (old != null && !defect.equals("duplicate-order")) {
            Order order = orders.get(old);
            if (order.quantity != quantity) throw new IllegalStateException("key reused for another request");
            return order;
        }
        if (quantity > stock) throw new IllegalStateException("insufficient stock");
        Order order = new Order(UUID.randomUUID().toString(), quantity,
                quantity * (defect.equals("wrong-total") ? 101L : 100L), "RESERVED", null);
        stock -= quantity; orders.put(order.id, order); requests.put(key, order.id);
        return order;
    }
    public synchronized Order get(String id) {
        Order order = orders.get(id);
        if (order == null) throw new NoSuchElementException("order not found");
        return order;
    }
    public synchronized Order pay(String id, String paymentId) {
        Order order = get(id);
        if (order.status.equals("PAID")) return order;
        if (!order.status.equals("RESERVED")) throw new IllegalStateException("order cannot be paid");
        if (paymentId == null || paymentId.isBlank()) throw new IllegalArgumentException("missing payment id");
        Order paid = new Order(id, order.quantity, order.total, "PAID", paymentId);
        orders.put(id, paid); events.add(new Event(UUID.randomUUID().toString(), id, "OrderPaid"));
        return paid;
    }
    public synchronized Order cancel(String id) {
        Order order = get(id);
        if (order.status.equals("CANCELLED")) return order;
        if (!order.status.equals("RESERVED")) throw new IllegalStateException("order cannot be cancelled");
        if (!defect.equals("leaked-stock")) stock += order.quantity;
        Order cancelled = new Order(id, order.quantity, order.total, "CANCELLED", null);
        orders.put(id, cancelled); return cancelled;
    }
    public synchronized boolean apply(Event event) { return applied.add(event.id); }
    public synchronized int stock() { return stock; }
    public synchronized int size() { return orders.size(); }
    public synchronized List<Event> events() { return List.copyOf(events); }
}
