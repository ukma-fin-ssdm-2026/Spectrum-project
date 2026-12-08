/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.currency;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.quarkus.runtime.annotations.RegisterForReflection;
import java.math.BigDecimal;
import java.util.Currency;

@RegisterForReflection
@JsonIgnoreProperties(ignoreUnknown = true)
public record Rate(
    @JsonProperty("base") Currency from, @JsonProperty("quote") Currency to, BigDecimal rate) {}
