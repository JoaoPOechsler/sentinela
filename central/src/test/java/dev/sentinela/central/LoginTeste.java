package dev.sentinela.central;

import static io.restassured.RestAssured.given;

import io.restassured.http.ContentType;
import io.restassured.specification.RequestSpecification;

/** Entra como administrador e devolve uma requisição já autenticada. */
final class LoginTeste {

    private LoginTeste() {
    }

    static RequestSpecification admin() {
        String cookie = given().redirects().follow(false)
                .contentType(ContentType.URLENC)
                .formParam("j_username", "admin")
                .formParam("j_password", "senha-de-teste")
                .post("/j_security_check")
                .then().statusCode(302)
                .extract().cookie("quarkus-credential");
        return given().cookie("quarkus-credential", cookie).contentType(ContentType.JSON);
    }
}
