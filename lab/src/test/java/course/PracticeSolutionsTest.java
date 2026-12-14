package course;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import com.github.tomakehurst.wiremock.WireMockServer;
import java.net.URI;
import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.*;

/** Executable solutions for the independent core exercises. */
class PracticeSolutionsTest {
    @ParameterizedTest @ValueSource(ints={1,100})
    void acceptedBoundaries(int q){var s=new Shop(200);var order=s.create("boundary",q);assertEquals(q*100L,order.total());assertEquals(200-q,s.stock());assertEquals(1,s.size());}
    @Test void newKeysRepresentNewActions() throws Exception {
        var s=new Shop(10);
        try(var app=new App(0,s,null)){
            var a=given().baseUri(app.baseUrl()).header("Idempotency-Key","a").body("{\"quantity\":2}").post("/orders");
            var b=given().baseUri(app.baseUrl()).header("Idempotency-Key","b").body("{\"quantity\":3}").post("/orders");
            assertEquals(201,a.statusCode());assertEquals(201,b.statusCode());
            String idA=a.path("id"),idB=b.path("id");assertNotEquals(idA,idB);
            assertEquals(200,given().baseUri(app.baseUrl()).get("/orders/"+idA).jsonPath().getInt("total"));
            assertEquals(300,given().baseUri(app.baseUrl()).get("/orders/"+idB).jsonPath().getInt("total"));
            assertEquals(5,given().baseUri(app.baseUrl()).get("/stock").jsonPath().getInt("available"));
        }
    }
    @Test void oversizeBodyCannotCreateOrder() throws Exception {
        var s=new Shop(10);try(var app=new App(0,s,null)){
            given().baseUri(app.baseUrl()).header("Idempotency-Key","big").body(" ".repeat(8193)).post("/orders").then().statusCode(413);
            assertEquals(10,s.stock());assertEquals(0,s.size());
        }
    }
    @Test void conflictLeavesOriginalOrder() throws Exception {
        var s=new Shop(10);try(var app=new App(0,s,null)){
            String id=given().baseUri(app.baseUrl()).header("Idempotency-Key","conflict").body("{\"quantity\":2}").post("/orders").path("id");
            given().baseUri(app.baseUrl()).header("Idempotency-Key","conflict").body("{\"quantity\":3}").post("/orders").then().statusCode(409);
            assertEquals(8,s.stock());assertEquals(1,s.size());assertEquals(2,s.get(id).quantity());
        }
    }
    @Test void cookieDoesNotLeakAcrossRequests() throws Exception {
        try(var app=new App(0,new Shop(10),null)){
            given().baseUri(app.baseUrl()).cookie("unrelated","x").get("/me").then().statusCode(401);
            var cookies=given().baseUri(app.baseUrl()).post("/login").cookies();
            given().baseUri(app.baseUrl()).cookies(cookies).get("/me").then().statusCode(200);
            given().baseUri(app.baseUrl()).get("/me").then().statusCode(401);
        }
    }
    @ParameterizedTest @ValueSource(ints={503,200})
    void rejectedDependencyDoesNotPay(int code) throws Exception {
        var wire=new WireMockServer(wireMockConfig().dynamicPort());wire.start();var s=new Shop(10);
        try(var app=new App(0,s,new PaymentClient(URI.create(wire.baseUrl()+"/capture")))){
            wire.stubFor(post(urlEqualTo("/capture")).willReturn(aResponse().withStatus(code).withHeader("Content-Type","application/json").withBody("{\"status\":\"CAPTURED\",\"paymentId\":\"\"}")));
            String id=given().baseUri(app.baseUrl()).header("Idempotency-Key","reject").body("{\"quantity\":2}").post("/orders").path("id");
            given().baseUri(app.baseUrl()).post("/orders/"+id+"/pay").then().statusCode(409);
            assertEquals("RESERVED",s.get(id).status());assertTrue(s.events().isEmpty());
            wire.verify(1,postRequestedFor(urlEqualTo("/capture")));
        }finally{wire.stop();}
    }
    @Test void transportBodyDoesNotChangeMoneyRule() throws Exception {
        try(var app=new App(0,new Shop(10),null)){
            var response=given().baseUri(app.baseUrl()).header("Idempotency-Key","schema").body("{\"quantity\":2}").post("/orders");
            assertDoesNotThrow(()->java.util.UUID.fromString(response.jsonPath().getString("id")));
            assertInstanceOf(Integer.class,response.jsonPath().get("total"));assertEquals(200,response.jsonPath().getInt("total"));
        }
    }
}
