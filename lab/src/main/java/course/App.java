package course;
import com.fasterxml.jackson.databind.*;
import com.sun.net.httpserver.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

public final class App implements AutoCloseable {
    private final HttpServer server;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final ObjectMapper json = new ObjectMapper();
    private final OrderStore shop;
    private final PaymentClient payments;
    public App(int port, OrderStore shop, PaymentClient payments) throws Exception {
        this.shop=shop; this.payments=payments;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1",port),0);
        server.setExecutor(executor); server.createContext("/",this::handle); server.start();
    }
    public String baseUrl() { return "http://127.0.0.1:"+server.getAddress().getPort(); }
    private void handle(HttpExchange x) throws java.io.IOException {
        try {
            String method=x.getRequestMethod(), path=x.getRequestURI().getPath();
            if (path.equals("/health") && method.equals("GET")) { send(x,200,Map.of("status","UP")); return; }
            if (path.equals("/stock") && method.equals("GET")) { send(x,200,Map.of("available",shop.stock())); return; }
            if (path.equals("/login") && method.equals("POST")) {
                x.getResponseHeaders().add("Set-Cookie","lab-session=training; Path=/; HttpOnly; SameSite=Lax");
                send(x,200,Map.of("authenticated",true)); return;
            }
            if (path.equals("/me") && method.equals("GET")) {
                boolean ok=Optional.ofNullable(x.getRequestHeaders().getFirst("Cookie")).orElse("").contains("lab-session=training");
                send(x,ok?200:401,Map.of("authenticated",ok)); return;
            }
            if (path.equals("/legacy") && method.equals("GET")) {
                x.getResponseHeaders().add("Location","/health"); send(x,302,Map.of()); return;
            }
            if (path.equals("/orders") && method.equals("POST")) {
                byte[] body=x.getRequestBody().readNBytes(8193);
                if (body.length>8192) { send(x,413,Map.of("error","body too large"));return; }
                JsonNode request=json.readTree(body);
                if (request==null || !request.path("quantity").isIntegralNumber() || !request.path("quantity").canConvertToInt())
                    throw new IllegalArgumentException("quantity must be an integer");
                Shop.Order order=shop.create(x.getRequestHeaders().getFirst("Idempotency-Key"), request.path("quantity").intValue());
                x.getResponseHeaders().add("Location","/orders/"+order.id()); send(x,201,order);return;
            }
            if(path.startsWith("/orders/")) {
                String[] parts=path.split("/");
                if(parts.length==3 && method.equals("GET")){send(x,200,shop.get(parts[2]));return;}
                if(parts.length==4 && method.equals("POST")) {
                    if(parts[3].equals("cancel")){send(x,200,shop.cancel(parts[2]));return;}
                    if(parts[3].equals("pay")) {
                        if(payments==null){send(x,503,Map.of("error","payment dependency not configured"));return;}
                        var order=shop.get(parts[2]);
                        if(order.status().equals("PAID")){send(x,200,order);return;}
                        send(x,200,shop.pay(order.id(),payments.capture(order)));return;
                    }
                }
            }
            send(x,404,Map.of("error","route not found"));
        } catch(NoSuchElementException e){send(x,404,Map.of("error",e.getMessage()));}
          catch(com.fasterxml.jackson.core.JsonProcessingException|IllegalArgumentException e){send(x,400,Map.of("error","invalid request"));}
          catch(IllegalStateException e){send(x,409,Map.of("error",e.getMessage()));}
          catch(Exception e){send(x,502,Map.of("error","dependency failed"));}
    }
    private void send(HttpExchange x,int status,Object body) throws java.io.IOException {
        byte[] bytes=json.writeValueAsString(body).getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().set("Content-Type","application/json; charset=utf-8");
        x.sendResponseHeaders(status,bytes.length);try(var out=x.getResponseBody()){out.write(bytes);}finally{x.close();}
    }
    public void close(){server.stop(0);executor.close();}
    public static void main(String[] args) throws Exception {
        int port=Integer.parseInt(System.getenv().getOrDefault("PORT","18080"));
        String payment=System.getenv("PAYMENT_URL");
        var app=new App(port,new Shop(100000,System.getenv().getOrDefault("LAB_DEFECT","none")),payment==null?null:new PaymentClient(URI.create(payment)));
        Runtime.getRuntime().addShutdownHook(new Thread(app::close));
        System.out.println("OrderLab "+app.baseUrl()+" (synthetic, memory storage)");
    }
}
