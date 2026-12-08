/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.currency;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import io.quarkus.rest.client.reactive.jackson.ClientObjectMapper;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

@Path("/v2")
@Produces(MediaType.APPLICATION_JSON)
@RegisterRestClient(configKey = "frankfurter")
public interface FrankfurterRestClient {
  @GET
  @Path("/rate/{base}/{quote}")
  Rate getRate(@PathParam("base") String base, @PathParam("quote") String quote);

  @GET
  @Path("/rates")
  List<Rate> getRates(@QueryParam("base") String base, @QueryParam("quotes") Set<String> quotes);

  @ClientObjectMapper
  static ObjectMapper responseMapper(ObjectMapper defaultMapper) {
    ObjectMapper mapper =
        defaultMapper
            .copy()
            .enable(
                DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES,
                DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES)
            .disable(
                DeserializationFeature.ACCEPT_SINGLE_VALUE_AS_ARRAY,
                DeserializationFeature.UNWRAP_SINGLE_VALUE_ARRAYS);
    mapper
        .coercionConfigFor(BigDecimal.class)
        .setCoercion(CoercionInputShape.String, CoercionAction.Fail);
    return mapper;
  }
}
