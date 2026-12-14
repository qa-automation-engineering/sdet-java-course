package course;
import org.junit.jupiter.api.*;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;
import org.apache.kafka.clients.consumer.*;
import org.apache.kafka.common.serialization.StringDeserializer;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

@Tag("infrastructure")
class InfrastructureTest {
    static PostgreSQLContainer<?> pg;
    static KafkaContainer kafka;
    DurableOrders store;
    @BeforeAll static void start(){
        pg=new PostgreSQLContainer<>(DockerImageName.parse("postgres:16.6-alpine"));pg.start();
        try{kafka=new KafkaContainer(DockerImageName.parse("apache/kafka-native:3.8.0"));kafka.start();}
        catch(RuntimeException e){pg.stop();throw e;}
    }
    @AfterAll static void stop(){if(kafka!=null)kafka.stop();if(pg!=null)pg.stop();}
    @BeforeEach void schema() throws Exception {
        store=new DurableOrders(pg.getJdbcUrl(),pg.getUsername(),pg.getPassword());
        try(var c=store.connection();var s=c.createStatement()){
            s.execute("DROP TABLE IF EXISTS projection,inbox,outbox,orders,stock CASCADE");
        }
        store.initialize();
    }
    long scalar(String sql) throws Exception {try(var c=store.connection();var s=c.createStatement();var r=s.executeQuery(sql)){r.next();return r.getLong(1);}}
    @Test void retrySurvivesNewRepositoryInstance() throws Exception {
        UUID id=store.create("retry",3);
        var restarted=new DurableOrders(pg.getJdbcUrl(),pg.getUsername(),pg.getPassword());
        assertEquals(id,restarted.create("retry",3));assertEquals(7,scalar("SELECT available FROM stock"));
        assertEquals(1,scalar("SELECT count(*) FROM orders"));
    }
    @Test void invalidOperationDoesNotPartiallyCommit() throws Exception {
        store.create("first",8);assertThrows(IllegalStateException.class,()->store.create("second",3));
        assertEquals(2,scalar("SELECT available FROM stock"));assertEquals(1,scalar("SELECT count(*) FROM orders"));
    }
    @Test void competingConnectionsDoNotOversell() throws Exception {
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()){
            var start=new CountDownLatch(1);var results=new ArrayList<Future<Boolean>>();
            for(int i=0;i<20;i++){final int k=i;results.add(pool.submit(()->{start.await();try{store.create("k"+k,1);return true;}catch(IllegalStateException e){return false;}}));}
            start.countDown();int accepted=0;for(var f:results)if(f.get(20,TimeUnit.SECONDS))accepted++;
            assertEquals(10,accepted);assertEquals(0,scalar("SELECT available FROM stock"));
        }
    }
    @Test void outboxAndPaymentCommitTogether() throws Exception {
        UUID order=store.create("pay",1), event=store.pay(order);
        assertEquals(event,store.pay(order));assertEquals(1,scalar("SELECT count(*) FROM outbox"));
        assertEquals(1,scalar("SELECT count(*) FROM orders WHERE status='PAID'"));
    }
    @Test void replayIsDurablyDeduplicated() throws Exception {
        UUID order=store.create("dup",1),event=store.pay(order);
        assertTrue(store.apply(event,order));assertFalse(store.apply(event,order));
        assertEquals(1,scalar("SELECT paid_count FROM projection"));
        assertEquals(1,scalar("SELECT count(*) FROM inbox"));
    }
    @Test void sameHttpServicePersistsAcrossRestart() throws Exception {
        String id;
        try(var app=new App(0,new PersistentShop(store),null)){
            id=io.restassured.RestAssured.given().baseUri(app.baseUrl())
                .header("Idempotency-Key","http-durable").body("{\"quantity\":3}")
                .post("/orders").then().statusCode(201).extract().path("id");
        }
        var restarted=new DurableOrders(pg.getJdbcUrl(),pg.getUsername(),pg.getPassword());
        try(var app=new App(0,new PersistentShop(restarted),null)){
            var response=io.restassured.RestAssured.given().baseUri(app.baseUrl()).get("/orders/"+id);
            assertEquals(200,response.statusCode());assertEquals(3,response.jsonPath().getInt("quantity"));
            String retry=io.restassured.RestAssured.given().baseUri(app.baseUrl())
                .header("Idempotency-Key","http-durable").body("{\"quantity\":3}")
                .post("/orders").then().statusCode(201).extract().path("id");
            assertEquals(id,retry);assertEquals(7,store.stock());
            io.restassured.RestAssured.given().baseUri(app.baseUrl()).post("/orders/"+id+"/cancel").then().statusCode(200);
            io.restassured.RestAssured.given().baseUri(app.baseUrl()).post("/orders/"+id+"/cancel").then().statusCode(200);
            assertEquals(10,store.stock());
        }
    }
    @Test void realKafkaRecoversAfterAcknowledgedSend() throws Exception {
        UUID order=store.create("kafka",1),event=store.pay(order);String topic="orders-"+UUID.randomUUID();
        Properties props=new Properties();props.put("bootstrap.servers",kafka.getBootstrapServers());
        props.put("group.id",UUID.randomUUID().toString());props.put("auto.offset.reset","earliest");
        props.put("enable.auto.commit","false");props.put("key.deserializer",StringDeserializer.class.getName());props.put("value.deserializer",StringDeserializer.class.getName());
        try(var relay=new EventRelay(store,kafka.getBootstrapServers());var consumer=new KafkaConsumer<String,String>(props)){
            assertThrows(IllegalStateException.class,()->relay.flush(topic,true));
            assertEquals(0,scalar("SELECT count(*) FROM outbox WHERE published"));
            assertEquals(1,relay.flush(topic,false));consumer.subscribe(List.of(topic));
            List<ConsumerRecord<String,String>> received=new ArrayList<>();long deadline=System.nanoTime()+Duration.ofSeconds(30).toNanos();
            while(received.size()<2&&System.nanoTime()<deadline)consumer.poll(Duration.ofMillis(200)).forEach(received::add);
            assertEquals(2,received.size(),"Both crash-window deliveries must be observed");
            for(var record:received){assertEquals(order.toString(),record.key());assertEquals(event+","+order,record.value());store.apply(event,order);}
            consumer.commitSync();assertEquals(1,scalar("SELECT paid_count FROM projection"));
        }
    }
}
