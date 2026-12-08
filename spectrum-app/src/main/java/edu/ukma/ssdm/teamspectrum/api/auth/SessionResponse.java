/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.api.auth;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

public record SessionResponse(
    @Schema(examples = {"worker@example.com"}) String email,
    @Schema(
            enumeration = {"CLIENT", "WORKER", "ADMIN"},
            examples = {"WORKER"})
        String role) {}
