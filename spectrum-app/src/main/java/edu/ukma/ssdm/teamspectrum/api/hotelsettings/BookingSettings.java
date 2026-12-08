/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.hotelsettings;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(description = "Hotel booking policy; all fields are required when replacing the policy")
public record BookingSettings(
    @Schema(
            required = true,
            examples = {"PT24H"})
        String pendingBookingExpiration,
    @Schema(
            required = true,
            examples = {"15:00"})
        String checkInTime,
    @Schema(
            required = true,
            examples = {"11:00"})
        String checkOutTime,
    @Schema(
            required = true,
            examples = {"Europe/Kyiv"})
        String timeZone) {}
