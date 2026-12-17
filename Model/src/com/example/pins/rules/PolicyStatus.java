package com.example.pins.rules;

import java.util.EnumSet;
import java.util.Set;

/** Policy lifecycle and the only legal transitions. */
public enum PolicyStatus {
    QUOTE, REFERRED, BOUND, ACTIVE, CANCELLED, EXPIRED;

    public Set<PolicyStatus> next() {
        switch (this) {
            case QUOTE:     return EnumSet.of(REFERRED, BOUND, CANCELLED);
            case REFERRED:  return EnumSet.of(QUOTE, CANCELLED);
            case BOUND:     return EnumSet.of(ACTIVE, CANCELLED);
            case ACTIVE:    return EnumSet.of(CANCELLED, EXPIRED);
            case CANCELLED: return EnumSet.of(ACTIVE);      // reinstatement
            default:        return EnumSet.noneOf(PolicyStatus.class);
        }
    }

    public void requireTransition(PolicyStatus to) {
        if (!next().contains(to)) {
            throw new ValidationException("Illegal policy status change " + this + " -> " + to);
        }
    }
}
