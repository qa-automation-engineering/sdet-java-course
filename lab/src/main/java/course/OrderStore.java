package course;
public interface OrderStore {
    Shop.Order create(String key,int quantity) throws Exception;
    Shop.Order get(String id) throws Exception;
    Shop.Order pay(String id,String paymentId) throws Exception;
    Shop.Order cancel(String id) throws Exception;
    int stock() throws Exception;
}
