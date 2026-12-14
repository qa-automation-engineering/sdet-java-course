package course;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import io.restassured.builder.RequestSpecBuilder;
import io.restassured.specification.RequestSpecification;
import com.github.tomakehurst.wiremock.WireMockServer;
import java.net.URI;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matching;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
class ApiTest {
    App app; Shop shop; RequestSpecification api;
    @BeforeEach void setup() throws Exception {shop=new Shop(10);app=new App(0,shop,null);api=new RequestSpecBuilder().setBaseUri(app.baseUrl()).build();}
    @AfterEach void cleanup(){app.close();}
    @Test void healthIsExplicit(){given().spec(api).get("/health").then().statusCode(200).contentType("application/json").body("status",equalTo("UP"));}
    @Test void createThenRead(){String id=given().spec(api).contentType("application/json").header("Idempotency-Key","first").body("{\"quantity\":3}").post("/orders").then().statusCode(201).header("Location",startsWith("/orders/")).body("total",equalTo(300)).extract().path("id");given().spec(api).get("/orders/"+id).then().statusCode(200).body("status",equalTo("RESERVED"),"quantity",equalTo(3));}
    @ParameterizedTest @ValueSource(strings={"{}","{\"quantity\":0}","{\"quantity\":1.5}","{\"quantity\":\"2\"}","{","{\"quantity\":2147483648}"})
    void badBodyLeavesStockUntouched(String body){given().spec(api).contentType("application/json").header("Idempotency-Key","bad").body(body).post("/orders").then().statusCode(400);assertEquals(10,shop.stock());}
    @Test void missingKeyRejected(){given().spec(api).body("{\"quantity\":1}").post("/orders").then().statusCode(400);}
    @Test void unknownOrder(){given().spec(api).get("/orders/missing").then().statusCode(404).body("error",equalTo("order not found"));}
    @Test void cookiesAreExplicit(){given().spec(api).get("/me").then().statusCode(401);var cookies=given().spec(api).post("/login").then().statusCode(200).extract().cookies();given().spec(api).cookies(cookies).get("/me").then().statusCode(200).body("authenticated",equalTo(true));}
    @Test void observeRedirectBeforeFollowing(){given().spec(api).redirects().follow(false).get("/legacy").then().statusCode(302).header("Location",equalTo("/health"));given().spec(api).redirects().follow(true).get("/legacy").then().statusCode(200).body("status",equalTo("UP"));}
    @Test void paymentDependencyIsControlled() throws Exception {
        var wire=new WireMockServer(wireMockConfig().dynamicPort());wire.start();
        try(var paidApp=new App(0,new Shop(10),new PaymentClient(URI.create(wire.baseUrl()+"/capture")))){
            wire.stubFor(post(urlEqualTo("/capture")).withHeader("Idempotency-Key",matching(".+")).withRequestBody(matchingJsonPath("$.amount",com.github.tomakehurst.wiremock.client.WireMock.equalTo("200"))).willReturn(okJson("{\"status\":\"CAPTURED\",\"paymentId\":\"p1\"}")));
            String id=given().baseUri(paidApp.baseUrl()).header("Idempotency-Key","pay").body("{\"quantity\":2}").post("/orders").path("id");
            for(int i=0;i<2;i++)given().baseUri(paidApp.baseUrl()).post("/orders/"+id+"/pay").then().statusCode(200).body("status",equalTo("PAID"),"paymentId",equalTo("p1"));
            wire.verify(1,postRequestedFor(urlEqualTo("/capture")));
        }finally{wire.stop();}
    }
    @Test void successfulHttpIsNotSuccessfulPayment() throws Exception {
        var wire=new WireMockServer(wireMockConfig().dynamicPort());wire.start();
        try(var paidApp=new App(0,new Shop(10),new PaymentClient(URI.create(wire.baseUrl()+"/capture")))){
            wire.stubFor(post(urlEqualTo("/capture")).willReturn(okJson("{\"status\":\"DECLINED\"}")));
            String id=given().baseUri(paidApp.baseUrl()).header("Idempotency-Key","decline").body("{\"quantity\":2}").post("/orders").path("id");
            given().baseUri(paidApp.baseUrl()).post("/orders/"+id+"/pay").then().statusCode(409);
            given().baseUri(paidApp.baseUrl()).get("/orders/"+id).then().body("status",equalTo("RESERVED"));
        }finally{wire.stop();}
    }
}
