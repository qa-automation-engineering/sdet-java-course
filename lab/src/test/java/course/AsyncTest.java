package course;
import org.junit.jupiter.api.Test;
import org.awaitility.core.ConditionTimeoutException;
import java.time.Duration;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;
class AsyncTest {
    @Test void eventuallyObservesOwnAction() throws Exception {
        var state=new AtomicReference<>("RESERVED");
        try(var executor=Executors.newSingleThreadScheduledExecutor()){
            executor.schedule(()->state.set("PAID"),50,TimeUnit.MILLISECONDS);
            await().atMost(Duration.ofSeconds(2)).pollInterval(Duration.ofMillis(20))
                .untilAsserted(()->assertEquals("PAID",state.get()));
        }
    }
    @Test void missingCompletionIsBounded(){
        var state=new AtomicReference<>("RESERVED");
        assertThrows(ConditionTimeoutException.class,()->await().atMost(Duration.ofMillis(150))
            .pollInterval(Duration.ofMillis(20)).untilAsserted(()->assertEquals("PAID",state.get())));
    }
}
