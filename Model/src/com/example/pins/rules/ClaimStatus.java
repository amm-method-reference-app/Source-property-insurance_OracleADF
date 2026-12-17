package com.example.pins.rules;

import java.util.EnumSet;
import java.util.Set;

/** Claim lifecycle and the only legal transitions. */
public enum ClaimStatus {
    OPEN, INVESTIGATE, SETTLED, CLOSED, DENIED;

    public Set<ClaimStatus> next() {
        switch (this) {
            case OPEN:        return EnumSet.of(INVESTIGATE, SETTLED, DENIED);
            case INVESTIGATE: return EnumSet.of(SETTLED, DENIED);
            case SETTLED:     return EnumSet.of(CLOSED);
            case DENIED:      return EnumSet.of(CLOSED);
            default:          return EnumSet.noneOf(ClaimStatus.class);
        }
    }

    public void requireTransition(ClaimStatus to) {
        if (!next().contains(to)) { throw new ValidationException("Illegal claim status change " + this + " -> " + to); }
    }

    /** Payments are allowed until the claim is closed or denied. */
    public boolean isPayable() { return this == OPEN || this == INVESTIGATE || this == SETTLED; }

    /** Assignment, reserving and fraud review need an unfinished claim. */
    public boolean isWorkable() { return this == OPEN || this == INVESTIGATE; }
}
