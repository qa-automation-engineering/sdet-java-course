package course;
import io.swagger.v3.parser.OpenAPIV3Parser;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static io.restassured.RestAssured.given;
class ContractTest {
    @Test void documentAndObservedCreateAgreeOnRequiredFields() throws Exception {
        var result=new OpenAPIV3Parser().readLocation("src/test/resources/openapi.yaml",null,null);
        assertNotNull(result.getOpenAPI(),()->String.valueOf(result.getMessages()));
        assertTrue(result.getMessages().isEmpty(),()->String.valueOf(result.getMessages()));
        var spec=result.getOpenAPI();var operation=spec.getPaths().get("/orders").getPost();
        assertTrue(operation.getResponses().containsKey("201"));
        io.swagger.v3.oas.models.media.Schema<?> schema=spec.getComponents().getSchemas().get("Order");
        try(var app=new App(0,new Shop(10),null)){
            var response=given().baseUri(app.baseUrl()).header("Idempotency-Key","contract").body("{\"quantity\":2}").post("/orders");
            assertEquals(201,response.statusCode());
            for(String field:schema.getRequired())assertNotNull(response.jsonPath().get(field),"required: "+field);
            assertInstanceOf(Integer.class,response.jsonPath().get("quantity"));
            assertEquals(200,response.jsonPath().getInt("total"));
            assertTrue(schema.getProperties().get("status").getEnum().contains(response.jsonPath().getString("status")));
        }
    }
}
