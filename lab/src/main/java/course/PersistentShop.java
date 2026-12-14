package course;
import java.util.UUID;

/** Same HTTP application, PostgreSQL-backed adapter introduced after the memory stage. */
public final class PersistentShop implements OrderStore {
    private final DurableOrders store;
    private UUID parse(String id){try{return UUID.fromString(id);}catch(IllegalArgumentException e){throw new java.util.NoSuchElementException("order not found");}}
    public PersistentShop(DurableOrders store){this.store=store;}
    public Shop.Order create(String key,int quantity) throws Exception {return store.read(store.create(key,quantity));}
    public Shop.Order get(String id) throws Exception {return store.read(parse(id));}
    public Shop.Order pay(String id,String paymentId) throws Exception {UUID uuid=parse(id);store.pay(uuid,paymentId);return store.read(uuid);}
    public Shop.Order cancel(String id) throws Exception {UUID uuid=parse(id);store.cancel(uuid);return store.read(uuid);}
    public int stock() throws Exception{return store.stock();}
}
