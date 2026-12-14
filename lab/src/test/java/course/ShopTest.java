package course;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
class ShopTest {
    @Test void quantityDefinesTotal(){assertEquals(300,new Shop(10).create("a",3).total());}
    @ParameterizedTest @ValueSource(ints={-1,0,101,Integer.MAX_VALUE})
    void invalidQuantityHasNoEffect(int q){var s=new Shop(10);assertThrows(IllegalArgumentException.class,()->s.create("a",q));assertEquals(10,s.stock());assertEquals(0,s.size());}
    @Test void retryDoesNotReserveTwice(){var s=new Shop(10);var a=s.create("a",3);assertEquals(a.id(),s.create("a",3).id());assertEquals(7,s.stock());assertEquals(1,s.size());}
    @Test void keyCannotChangeMeaning(){var s=new Shop(10);s.create("a",2);assertThrows(IllegalStateException.class,()->s.create("a",3));assertEquals(8,s.stock());}
    @Test void cancellationRestoresStockExactlyOnce(){var s=new Shop(10);var a=s.create("a",3);s.cancel(a.id());s.cancel(a.id());assertEquals(10,s.stock());}
    @Test void paymentCreatesOneEvent(){var s=new Shop(10);var a=s.create("a",2);s.pay(a.id(),"p1");s.pay(a.id(),"p1");assertEquals(1,s.events().size());assertEquals(8,s.stock());}
    @Test void paidOrderCannotBeCancelled(){var s=new Shop(10);var a=s.create("a",2);s.pay(a.id(),"p1");assertThrows(IllegalStateException.class,()->s.cancel(a.id()));}
    @Test void duplicateEventIsIgnored(){var s=new Shop(10);var e=new Shop.Event("e","o","OrderPaid");assertTrue(s.apply(e));assertFalse(s.apply(e));}
    @Test void competingReservationsConserveStock() throws Exception {
        var s=new Shop(10);var start=new CountDownLatch(1);
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()){
            var results=new ArrayList<Future<Boolean>>();
            for(int i=0;i<30;i++){final int key=i;results.add(pool.submit(()->{start.await();try{s.create("k"+key,1);return true;}catch(IllegalStateException e){return false;}}));}
            start.countDown();int accepted=0;for(var f:results)if(f.get(5,TimeUnit.SECONDS))accepted++;
            assertEquals(10,accepted);assertEquals(0,s.stock());assertEquals(10,s.size());
        }
    }
    @Test void meaningfulAssertionsDetectPreparedDefects(){
        assertThrows(AssertionError.class,()->assertEquals(300,new Shop(10,"wrong-total").create("a",3).total()));
        var duplicate=new Shop(10,"duplicate-order");String id=duplicate.create("a",2).id();
        assertThrows(AssertionError.class,()->assertEquals(id,duplicate.create("a",2).id()));
        var leaked=new Shop(10,"leaked-stock");leaked.cancel(leaked.create("a",2).id());
        assertThrows(AssertionError.class,()->assertEquals(10,leaked.stock()));
    }
}
