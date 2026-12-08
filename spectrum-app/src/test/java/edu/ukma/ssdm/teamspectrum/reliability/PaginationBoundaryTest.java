/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.reliability;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import edu.ukma.ssdm.teamspectrum.logic.hotel.HotelRepository;
import edu.ukma.ssdm.teamspectrum.logic.hotel.HotelSearchPage;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Boundary values of the pagination parameters. The offset is page × limit; a page so large that
 * the offset does not fit into an int used to end in an ArithmeticException (500).
 */
@QuarkusTest
@TestProfile(BaseTestProfile.class)
@Tag("reliability")
class PaginationBoundaryTest {
  static final int maxLimit = 100;
  static final int maxPage = Integer.MAX_VALUE / maxLimit;

  @InjectMock HotelRepository repository;

  @Test
  void largestPageWhoseOffsetFitsIsAccepted() {
    when(repository.findPage(any(), anyInt(), anyInt()))
        .thenReturn(new HotelSearchPage(List.of(), 0));

    given()
        .queryParam("page", maxPage)
        .queryParam("limit", maxLimit)
        .when()
        .get("/v1/api/hotels")
        .then()
        .statusCode(200)
        .body("items.size()", equalTo(0));

    verify(repository).findPage(any(), eq(maxPage * maxLimit), eq(maxLimit));
  }

  @Test
  void pageWhoseOffsetOverflowsIsRejectedWithClearError() {
    given()
        .queryParam("page", Integer.MAX_VALUE)
        .queryParam("limit", maxLimit)
        .when()
        .get("/v1/api/hotels")
        .then()
        .statusCode(400)
        .body("fields.path", hasItem("page"));

    verify(repository, never()).findPage(any(), anyInt(), anyInt());
  }

  @Test
  void roomPageWhoseOffsetOverflowsIsRejectedWithClearError() {
    given()
        .queryParam("page", Integer.MAX_VALUE)
        .queryParam("limit", maxLimit)
        .when()
        .get("/v1/api/hotels/" + java.util.UUID.randomUUID() + "/rooms")
        .then()
        .statusCode(400)
        .body("fields.path", hasItem("page"));
  }

  @ParameterizedTest
  @CsvSource({"-1, 10, page", "0, 0, limit", "0, 101, limit"})
  void valuesJustOutsideTheLimitsAreRejected(int page, int limit, String field) {
    given()
        .queryParam("page", page)
        .queryParam("limit", limit)
        .when()
        .get("/v1/api/hotels")
        .then()
        .statusCode(400)
        .body("fields.path", hasItem(field));
  }
}
