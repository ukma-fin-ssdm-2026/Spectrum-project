/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.room;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import edu.ukma.ssdm.teamspectrum.logic.common.SortOrder;
import edu.ukma.ssdm.teamspectrum.logic.common.db.RetryingTransactions;
import edu.ukma.ssdm.teamspectrum.logic.currency.CatalogExchangeRates;
import edu.ukma.ssdm.teamspectrum.logic.currency.CurrencyFetchResult.CurrencyFetchFail;
import edu.ukma.ssdm.teamspectrum.logic.currency.CurrencyFetchResult.CurrencyFetchSuccess;
import edu.ukma.ssdm.teamspectrum.logic.hotel.HotelRepositoryImpl;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.javamoney.moneta.Money;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class RoomServiceTest {
  private static final UUID HOTEL_ID = UUID.randomUUID();
  private static final UUID ROOM_ID = UUID.randomUUID();
  private static final Instant NOW = Instant.parse("2030-01-01T00:00:00Z");

  private final RoomRepository repository = mock(RoomRepository.class);
  private final HotelRepositoryImpl hotels = mock(HotelRepositoryImpl.class);
  private final RetryingTransactions transactions = mock(RetryingTransactions.class);
  private final CatalogExchangeRates exchangeRates = mock(CatalogExchangeRates.class);
  private final DSLContext tx = mock(DSLContext.class);
  private final RoomService service =
      new RoomServiceImpl(
          repository, hotels, transactions, Clock.fixed(NOW, ZoneOffset.UTC), exchangeRates);

  @BeforeEach
  void runTransactionsInline() {
    when(transactions.execute(any())).thenAnswer(call -> run(call.getArgument(0)));
    when(transactions.execute(any(), any())).thenAnswer(call -> run(call.getArgument(0)));
    when(exchangeRates.ratesFor(Set.of())).thenReturn(new CurrencyFetchSuccess(Map.of()));
  }

  @Test
  void createReturnsConflictWhenInsertFindsDuplicateNumber() {
    var request =
        new CreateRoomCommand(
            ROOM_ID, "101", RoomType.SINGLE, Money.of(100, "USD"), RoomStatus.ACTIVE, Set.of());
    when(hotels.lockHotelForRoomMutation(tx, HOTEL_ID)).thenReturn(true);
    when(repository.insert(tx, HOTEL_ID, request)).thenReturn(Optional.empty());

    assertInstanceOf(
        RoomMutationResult.RoomNumberConflict.class, service.create(HOTEL_ID, request));
    verify(repository).insert(tx, HOTEL_ID, request);
  }

  @Test
  void createFetchesHotelAndRequestedCurrenciesBeforeWritingEvenIfCurrenciesChange() {
    var price = Money.of(100, "CAD");
    var request =
        new CreateRoomCommand(ROOM_ID, "101", RoomType.SINGLE, price, RoomStatus.ACTIVE, Set.of());
    var room =
        new RoomRecord(
            ROOM_ID, HOTEL_ID, "101", RoomType.SINGLE, price, RoomStatus.ACTIVE, Set.of());
    var euroRate = new BigDecimal("1.25");
    var canadianDollarRate = new BigDecimal("0.75");
    var poundRate = new BigDecimal("1.30");
    when(hotels.foreignRoomCurrencies(tx, HOTEL_ID))
        .thenReturn(Set.of("EUR"))
        .thenReturn(Set.of("EUR", "GBP"));
    when(exchangeRates.ratesFor(Set.of("EUR", "CAD")))
        .thenReturn(new CurrencyFetchSuccess(Map.of("EUR", euroRate, "CAD", canadianDollarRate)));
    when(exchangeRates.ratesFor(Set.of("GBP")))
        .thenReturn(new CurrencyFetchSuccess(Map.of("GBP", poundRate)));
    when(hotels.lockHotelForRoomMutation(tx, HOTEL_ID)).thenReturn(true);
    when(repository.insert(tx, HOTEL_ID, request)).thenReturn(Optional.of(room));

    assertEquals(new RoomMutationResult.Success(room), service.create(HOTEL_ID, request));

    var order = inOrder(hotels, exchangeRates, repository);
    order.verify(hotels).foreignRoomCurrencies(tx, HOTEL_ID);
    order.verify(exchangeRates).ratesFor(Set.of("EUR", "CAD"));
    order.verify(hotels).lockHotelForRoomMutation(tx, HOTEL_ID);
    order.verify(hotels).foreignRoomCurrencies(tx, HOTEL_ID);
    order.verify(exchangeRates).ratesFor(Set.of("GBP"));
    order.verify(hotels).lockHotelForRoomMutation(tx, HOTEL_ID);
    order.verify(hotels).foreignRoomCurrencies(tx, HOTEL_ID);
    order.verify(repository).insert(tx, HOTEL_ID, request);
    order
        .verify(hotels)
        .recalculateStartingPrice(
            tx, HOTEL_ID, Map.of("EUR", euroRate, "CAD", canadianDollarRate, "GBP", poundRate));
    verify(repository).insert(tx, HOTEL_ID, request);
  }

  @Test
  void updatesRoomWithoutRecalculatingHotelPriceWhenConcurrentCurrencyIsUnavailable() {
    var request = new UpdateRoomCommand("102", null, null, null, null);
    var price = Money.of(100, "USD");
    var existing =
        new RoomRecord(
            ROOM_ID, HOTEL_ID, "101", RoomType.SINGLE, price, RoomStatus.ACTIVE, Set.of());
    var updated =
        new RoomRecord(
            ROOM_ID, HOTEL_ID, "102", RoomType.SINGLE, price, RoomStatus.ACTIVE, Set.of());
    when(hotels.foreignRoomCurrencies(tx, HOTEL_ID)).thenReturn(Set.of()).thenReturn(Set.of("GBP"));
    when(hotels.lockHotelForRoomMutation(tx, HOTEL_ID)).thenReturn(true);
    when(exchangeRates.ratesFor(Set.of("GBP"))).thenReturn(new CurrencyFetchFail());
    when(repository.lockAndAdvanceBookingRevision(tx, HOTEL_ID, ROOM_ID))
        .thenReturn(Optional.of(existing));
    when(repository.update(tx, updated)).thenReturn(updated);

    assertEquals(
        new RoomMutationResult.Success(updated), service.update(HOTEL_ID, ROOM_ID, request));

    var order = inOrder(hotels, exchangeRates, repository);
    order.verify(hotels).lockHotelForRoomMutation(tx, HOTEL_ID);
    order.verify(exchangeRates).ratesFor(Set.of("GBP"));
    order.verify(hotels).lockHotelForRoomMutation(tx, HOTEL_ID);
    order.verify(repository).update(tx, updated);
    verify(hotels, never()).recalculateStartingPrice(any(), any(), any());
  }

  @Test
  void updateStopsWhenCurrentOrFutureBookingExists() {
    var request = new UpdateRoomCommand("102", null, null, null, null);
    var existing =
        new RoomRecord(
            ROOM_ID,
            HOTEL_ID,
            "101",
            RoomType.SINGLE,
            Money.of(100, "USD"),
            RoomStatus.ACTIVE,
            Set.of());
    when(hotels.lockHotelForRoomMutation(tx, HOTEL_ID)).thenReturn(true);
    when(repository.lockAndAdvanceBookingRevision(tx, HOTEL_ID, ROOM_ID))
        .thenReturn(Optional.of(existing));
    when(repository.hasCurrentOrFutureBooking(tx, ROOM_ID, NOW)).thenReturn(true);

    assertInstanceOf(
        RoomMutationResult.BookingConflict.class, service.update(HOTEL_ID, ROOM_ID, request));
  }

  @Test
  void findPageCalculatesOffsetAndPassesLimitToRepository() {
    var criteria = criteria(2, 5);
    when(repository.countRooms(tx, HOTEL_ID, criteria, NOW)).thenReturn(13L);
    when(repository.findRooms(tx, HOTEL_ID, criteria, 10, 5, NOW)).thenReturn(List.of());

    assertEquals(new RoomPage(List.of(), 13), service.findPage(HOTEL_ID, criteria));

    verify(repository).findRooms(tx, HOTEL_ID, criteria, 10, 5, NOW);
  }

  @Test
  void findPageThrowsOnOffsetOverflowWithoutOpeningTransaction() {
    var criteria = criteria(Integer.MAX_VALUE, 2);

    assertThrows(ArithmeticException.class, () -> service.findPage(HOTEL_ID, criteria));

    verifyNoInteractions(transactions, repository);
  }

  @Test
  void findByIdReturnsEmptyWhenRoomIsMissing() {
    var result = Optional.<RoomRecord>empty();
    when(repository.findById(tx, HOTEL_ID, ROOM_ID)).thenReturn(result);

    assertSame(result, service.findById(HOTEL_ID, ROOM_ID));

    verify(repository).findById(tx, HOTEL_ID, ROOM_ID);
  }

  private Object run(Function<DSLContext, ?> operation) {
    return operation.apply(tx);
  }

  private static RoomSearchCriteria criteria(int page, int limit) {
    return new RoomSearchCriteria(
        null, null, null, null, BigDecimal.ZERO, null, Set.of(), null, SortOrder.ASC, page, limit);
  }
}
