/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.common.error;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** An error the client can show to the user as it is. */
public record ErrorMessage(
    @Schema(examples = {"The database did not respond in time. Please try again later."})
        String message) {}
