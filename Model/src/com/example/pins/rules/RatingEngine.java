package com.example.pins.rules;

/** Premium rating. Pure functions, no datastore access. Rates are basis points of the sum insured. */
public final class RatingEngine {
    public static final long BASE_RATE_BP = 35;

    public static final class Result {
        public final long premium;
        public final boolean referral;
        public final String referralReason;
        Result(long premium, boolean referral, String reason) { this.premium = premium; this.referral = referral; this.referralReason = reason; }
    }

    private RatingEngine() { }

    public static long constructionFactorPercent(String construction) {
        if ("WOOD".equals(construction)) { return 130; }
        if ("BRICK".equals(construction)) { return 100; }
        if ("CONCRETE".equals(construction)) { return 90; }
        if ("STEEL".equals(construction)) { return 85; }
        throw new ValidationException("Unknown construction type: " + construction);
    }

    public static long ageFactorPercent(int yearBuilt, int currentYear) {
        int age = currentYear - yearBuilt;
        if (age < 0) { throw new ValidationException("Year built is in the future"); }
        if (age <= 10) { return 90; }
        if (age <= 40) { return 100; }
        if (age <= 70) { return 115; }
        return 135;
    }

    public static long deductibleCreditPercent(long deductible, long sumInsured) {
        if (deductible < 0 || deductible >= sumInsured) { throw new ValidationException("Deductible must be between 0 and the sum insured"); }
        long pct = deductible * 100 / sumInsured;
        return pct >= 2 ? 90 : (pct >= 1 ? 95 : 100);
    }

    public static Result rate(long sumInsured, long deductible, String construction, int yearBuilt,
                              int currentYear, boolean floodZone, long referralThreshold) {
        Money.requirePositive(sumInsured);
        long premium = Money.applyBasisPoints(sumInsured, BASE_RATE_BP);
        premium = premium * constructionFactorPercent(construction) / 100;
        premium = premium * ageFactorPercent(yearBuilt, currentYear) / 100;
        premium = premium * deductibleCreditPercent(deductible, sumInsured) / 100;
        if (floodZone) { premium = premium * 125 / 100; }
        String reason = null;
        if (sumInsured >= referralThreshold) { reason = "Sum insured at or above referral threshold"; }
        else if (floodZone && ageFactorPercent(yearBuilt, currentYear) >= 135) { reason = "Old building in flood zone"; }
        return new Result(premium, reason != null, reason);
    }
}
