package dev.sentinela.demo;

import static io.restassured.RestAssured.get;
import static io.restassured.RestAssured.post;

import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

@QuarkusTest
class SistemaDemoResourceTest {

    @Test
    void derrubaEReliga() {
        get("/sistemas/loja").then().statusCode(200);
        post("/sistemas/loja/derrubar").then().statusCode(204);
        get("/sistemas/loja").then().statusCode(503);
        get("/sistemas/estoque").then().statusCode(200);
        post("/sistemas/loja/religar").then().statusCode(204);
        get("/sistemas/loja").then().statusCode(200);
    }

    @Test
    void nomeDesconhecido() {
        get("/sistemas/xpto").then().statusCode(404);
        post("/sistemas/xpto/derrubar").then().statusCode(404);
    }
}
