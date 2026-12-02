package de.campusshop.dispatch.service;

import de.campusshop.dispatch.model.Tariff;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ChargeCalculatorTest {
    private final ChargeCalculator calculator = new ChargeCalculator();

    @Test
    void trf1At2point5KgCosts8point25() {
        // (4.50 + 1.20 × 2.5) × 1.10 = 7.50 × 1.10 = 8.25
        Tariff trf1 = new Tariff("TRF-1", "Standard",
                new BigDecimal("4.50"), new BigDecimal("1.20"), new BigDecimal("0.10"));

        BigDecimal charge = calculator.charge(trf1, new BigDecimal("2.5"));
        assertEquals(new BigDecimal("8.25"), charge);
    }

    @Test
    void trf2At0point8KgCosts8point74() {
        // (6.00 + 2.00 × 0.8) × 1.15 = 7.60 × 1.15 = 8.740 -> 8.74
        Tariff trf2 = new Tariff("TRF-2", "Express",
                new BigDecimal("6.00"), new BigDecimal("2.00"), new BigDecimal("0.15"));

        BigDecimal charge = calculator.charge(trf2, new BigDecimal("0.8"));
        assertEquals(new BigDecimal("8.74"), charge);
    }

    @Test
    void exactHalfCentRoundsUp() {
        // (1.00 + 0.00 × 1) × 1.005 = 1.005 -> HALF_UP gives 1.01
        Tariff tariff = new Tariff("TRF-X", "Test",
                new BigDecimal("1.00"), new BigDecimal("0.00"), new BigDecimal("0.005"));

        BigDecimal charge = calculator.charge(tariff, new BigDecimal("1"));
        assertEquals(new BigDecimal("1.01"), charge);
    }

    @Test
    void belowHalfCentRoundsDown() {
        // (1.00 + 0.00 × 1) × 1.004 = 1.004 -> 1.00
        Tariff tariff = new Tariff("TRF-X", "Test",
                new BigDecimal("1.00"), new BigDecimal("0.00"), new BigDecimal("0.004"));

        BigDecimal charge = calculator.charge(tariff, new BigDecimal("1"));
        assertEquals(new BigDecimal("1.00"), charge);
    }

    // T8 (R4): boundary values on the weight and the formula

    @Test
    void tinyWeightStillPaysTheBaseFee() {
        // (4.50 + 1.20 × 0.001) × 1.10 = 4.5012 × 1.10 = 4.95132 -> 4.95
        Tariff trf1 = new Tariff("TRF-1", "Standard",
                new BigDecimal("4.50"), new BigDecimal("1.20"), new BigDecimal("0.10"));

        assertEquals(new BigDecimal("4.95"), calculator.charge(trf1, new BigDecimal("0.001")));
    }

    @Test
    void veryLargeWeightKeepsFullPrecision() {
        // (4.50 + 1.20 × 10000) × 1.10 = 12004.50 × 1.10 = 13204.95
        Tariff trf1 = new Tariff("TRF-1", "Standard",
                new BigDecimal("4.50"), new BigDecimal("1.20"), new BigDecimal("0.10"));

        assertEquals(new BigDecimal("13204.95"), calculator.charge(trf1, new BigDecimal("10000")));
    }

    @Test
    void roundingHappensOnceAtTheEnd() {
        // (4.50 + 1.20 × 2.345) × 1.10 = 7.314 × 1.10 = 8.0454 -> 8.05
        // rounding the subtotal first (7.31 × 1.10 = 8.041 -> 8.04) would give the wrong answer
        Tariff trf1 = new Tariff("TRF-1", "Standard",
                new BigDecimal("4.50"), new BigDecimal("1.20"), new BigDecimal("0.10"));

        assertEquals(new BigDecimal("8.05"), calculator.charge(trf1, new BigDecimal("2.345")));
    }

    @Test
    void zeroSurchargeLeavesTheSubtotalUnchanged() {
        // (4.50 + 1.20 × 2.5) × (1 + 0) = 7.50
        Tariff noSurcharge = new Tariff("TRF-X", "Test",
                new BigDecimal("4.50"), new BigDecimal("1.20"), new BigDecimal("0"));

        assertEquals(new BigDecimal("7.50"), calculator.charge(noSurcharge, new BigDecimal("2.5")));
    }
}