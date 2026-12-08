/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.hotelsettings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import edu.ukma.ssdm.teamspectrum.api.common.parse.ParseResult;
import edu.ukma.ssdm.teamspectrum.logic.hotelsettings.HotelBookingSettings;
import java.time.LocalTime;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

@Tag("unit")
class BookingSettingsFactoryTest {
  private final BookingSettingsFactory factory = new BookingSettingsFactory();

  @Test
  void validPolicyRoundTrips() {
    var api = new BookingSettings("PT24H", "15:00", "11:00", "Europe/Kyiv");
    var logic =
        new HotelBookingSettings(86400, LocalTime.of(15, 0), LocalTime.of(11, 0), "Europe/Kyiv");
    assertEquals(new ParseResult.Valid<>(logic), factory.create(api));
    assertEquals(api, factory.toApi(logic));
    assertInstanceOf(
        ParseResult.Valid.class,
        factory.create(new BookingSettings("PT1S", "15:00:01", "15:00:01", "UTC")));
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"PT0S", "-PT1H", "PT0.001S", "a day", "PT99999999999999999999999999H"})
  void expirationMustBePositiveWholeSeconds(String expiration) {
    assertInstanceOf(
        ParseResult.Invalid.class,
        factory.create(new BookingSettings(expiration, "15:00", "11:00", "UTC")));
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"25:00", "15:00:00.001", "noon"})
  void checkinMustBeValidWholeSeconds(String time) {
    assertInstanceOf(
        ParseResult.Invalid.class,
        factory.create(new BookingSettings("PT1H", time, "11:00", "UTC")));
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"invalid", "Europe/Unknown"})
  void zoneMustExist(String zone) {
    assertInstanceOf(
        ParseResult.Invalid.class,
        factory.create(new BookingSettings("PT1H", "15:00", "11:00", zone)));
  }

  @Test
  void missingFieldsProduceIssuesWithoutThrowing() {
    var result =
        assertInstanceOf(
            ParseResult.Invalid.class, factory.create(new BookingSettings(null, null, null, null)));
    assertEquals(4, result.issues().size());
    assertInstanceOf(ParseResult.Invalid.class, factory.create(null));
  }
}
