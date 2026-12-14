package course;
import org.apache.kafka.clients.producer.*;
import org.apache.kafka.common.serialization.StringSerializer;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Teaching relay: single worker, at-least-once delivery; stable event identity. */
public final class EventRelay implements AutoCloseable {
    private final DurableOrders orders;
    private final KafkaProducer<String,String> producer;
    public EventRelay(DurableOrders orders,String bootstrap){
        this.orders=orders;
        Properties p=new Properties();p.put("bootstrap.servers",bootstrap);p.put("acks","all");
        p.put("key.serializer",StringSerializer.class.getName());p.put("value.serializer",StringSerializer.class.getName());
        p.put("delivery.timeout.ms",10000);p.put("request.timeout.ms",5000);p.put("max.block.ms",10000);
        producer=new KafkaProducer<>(p);
    }
    public int flush(String topic,boolean stopAfterSend) throws Exception {
        int count=0;
        try(var c=orders.connection();var p=c.prepareStatement("SELECT event_id,order_id FROM outbox WHERE NOT published ORDER BY event_id");var r=p.executeQuery()){
            while(r.next()){
                UUID event=r.getObject(1,UUID.class),order=r.getObject(2,UUID.class);
                producer.send(new ProducerRecord<>(topic,order.toString(),event+","+order)).get(15,TimeUnit.SECONDS);
                if(stopAfterSend)throw new IllegalStateException("synthetic crash after broker ack");
                try(var update=c.prepareStatement("UPDATE outbox SET published=true WHERE event_id=?")){update.setObject(1,event);update.executeUpdate();}
                count++;
            }
        }
        return count;
    }
    public void close(){producer.close(Duration.ofSeconds(5));}
}
