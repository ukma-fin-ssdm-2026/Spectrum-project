/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.booking;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

public record CancelBooking(@Schema(maxLength = 1000) String reason) {}
