package course;
import java.sql.*;
import java.util.UUID;

/** Stage 2: PostgreSQL transactions. Each test owns a fresh database. */
public final class DurableOrders {
    private final String url,user,password;
    public DurableOrders(String url,String user,String password){this.url=url;this.user=user;this.password=password;}
    public Connection connection() throws SQLException{return DriverManager.getConnection(url,user,password);}
    public void initialize() throws SQLException {
        try(var c=connection();var s=c.createStatement()){
            s.execute("CREATE TABLE stock(id integer PRIMARY KEY, available integer NOT NULL CHECK(available>=0))");
            s.execute("INSERT INTO stock VALUES (1,10)");
            s.execute("CREATE TABLE orders(id uuid PRIMARY KEY, request_key text UNIQUE NOT NULL, quantity integer CHECK(quantity>0), status text NOT NULL, payment_id text)");
            s.execute("CREATE TABLE outbox(event_id uuid PRIMARY KEY, order_id uuid NOT NULL REFERENCES orders(id), type text NOT NULL, published boolean NOT NULL DEFAULT false)");
            s.execute("CREATE TABLE inbox(event_id uuid PRIMARY KEY, order_id uuid NOT NULL)");
            s.execute("CREATE TABLE projection(order_id uuid PRIMARY KEY, paid_count integer NOT NULL)");
        }
    }
    public UUID create(String key,int quantity) throws SQLException {
        if(key==null||key.isBlank()||key.length()>100||quantity<1||quantity>100)throw new IllegalArgumentException("invalid request");
        try(var c=connection()){
            c.setAutoCommit(false);
            try {
                // Serialize requests for the same key across processes, not only Java threads.
                try(var p=c.prepareStatement("SELECT pg_advisory_xact_lock(hashtextextended(?,0))")){p.setString(1,key);p.execute();}
                try(var p=c.prepareStatement("SELECT id, quantity FROM orders WHERE request_key=?")){
                    p.setString(1,key);try(var r=p.executeQuery()){if(r.next()){
                        if(r.getInt(2)!=quantity)throw new IllegalStateException("key conflict");
                        UUID id=r.getObject(1,UUID.class);c.commit();return id;
                    }}
                }
                try(var p=c.prepareStatement("UPDATE stock SET available=available-? WHERE id=1 AND available>=?")){
                    p.setInt(1,quantity);p.setInt(2,quantity);if(p.executeUpdate()!=1)throw new IllegalStateException("insufficient stock");
                }
                UUID id=UUID.randomUUID();
                try(var p=c.prepareStatement("INSERT INTO orders(id,request_key,quantity,status) VALUES (?,?,?,'RESERVED')")){
                    p.setObject(1,id);p.setString(2,key);p.setInt(3,quantity);p.executeUpdate();
                }
                c.commit();return id;
            }catch(SQLException|RuntimeException e){c.rollback();throw e;}
        }
    }
    public UUID pay(UUID id) throws SQLException {
        return pay(id,"synthetic-payment");
    }
    public UUID pay(UUID id,String paymentId) throws SQLException {
        if(paymentId==null||paymentId.isBlank())throw new IllegalArgumentException("missing payment id");
        try(var c=connection()){
            c.setAutoCommit(false);
            try{
                String state;
                try(var p=c.prepareStatement("SELECT status FROM orders WHERE id=? FOR UPDATE")){
                    p.setObject(1,id);try(var r=p.executeQuery()){if(!r.next())throw new IllegalArgumentException("unknown order");state=r.getString(1);}
                }
                if(state.equals("PAID")){
                    try(var p=c.prepareStatement("SELECT event_id FROM outbox WHERE order_id=?")){
                        p.setObject(1,id);try(var r=p.executeQuery()){r.next();UUID event=r.getObject(1,UUID.class);c.commit();return event;}
                    }
                }
                if(!state.equals("RESERVED"))throw new IllegalStateException("order cannot be paid");
                UUID event=UUID.randomUUID();
                try(var p=c.prepareStatement("UPDATE orders SET status='PAID',payment_id=? WHERE id=?")){p.setString(1,paymentId);p.setObject(2,id);p.executeUpdate();}
                try(var p=c.prepareStatement("INSERT INTO outbox(event_id,order_id,type) VALUES (?,?,'OrderPaid')")){p.setObject(1,event);p.setObject(2,id);p.executeUpdate();}
                c.commit();return event;
            }catch(SQLException|RuntimeException e){c.rollback();throw e;}
        }
    }
    public boolean apply(UUID event,UUID order) throws SQLException {
        try(var c=connection()){
            c.setAutoCommit(false);
            try{
                int inserted;
                try(var p=c.prepareStatement("INSERT INTO inbox VALUES (?,?) ON CONFLICT DO NOTHING")){p.setObject(1,event);p.setObject(2,order);inserted=p.executeUpdate();}
                if(inserted==1)try(var p=c.prepareStatement("INSERT INTO projection VALUES (?,1) ON CONFLICT(order_id) DO UPDATE SET paid_count=projection.paid_count+1")){p.setObject(1,order);p.executeUpdate();}
                c.commit();return inserted==1;
            }catch(SQLException|RuntimeException e){c.rollback();throw e;}
        }
    }
    public Shop.Order read(UUID id) throws SQLException {
        try(var c=connection();var p=c.prepareStatement("SELECT quantity,status,payment_id FROM orders WHERE id=?")){
            p.setObject(1,id);try(var r=p.executeQuery()){
                if(!r.next())throw new java.util.NoSuchElementException("order not found");
                int q=r.getInt(1);return new Shop.Order(id.toString(),q,q*100L,r.getString(2),r.getString(3));
            }
        }
    }
    public int stock() throws SQLException {
        try(var c=connection();var s=c.createStatement();var r=s.executeQuery("SELECT available FROM stock WHERE id=1")){r.next();return r.getInt(1);}
    }
    public void cancel(UUID id) throws SQLException {
        try(var c=connection()){
            c.setAutoCommit(false);
            try{
                String state;int quantity;
                try(var p=c.prepareStatement("SELECT quantity,status FROM orders WHERE id=? FOR UPDATE")){
                    p.setObject(1,id);try(var r=p.executeQuery()){
                        if(!r.next())throw new java.util.NoSuchElementException("order not found");
                        quantity=r.getInt(1);state=r.getString(2);
                    }
                }
                if(state.equals("CANCELLED")){c.commit();return;}
                if(!state.equals("RESERVED"))throw new IllegalStateException("order cannot be cancelled");
                try(var p=c.prepareStatement("UPDATE stock SET available=available+? WHERE id=1")){p.setInt(1,quantity);p.executeUpdate();}
                try(var p=c.prepareStatement("UPDATE orders SET status='CANCELLED' WHERE id=?")){p.setObject(1,id);p.executeUpdate();}
                c.commit();
            }catch(SQLException|RuntimeException e){c.rollback();throw e;}
        }
    }
}
