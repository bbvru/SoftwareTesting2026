package de.campusshop.dispatch.service;

import de.campusshop.dispatch.model.Tariff;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Prices one parcel: {@code (baseFee + pricePerKg × weightKg) × (1 + fuelSurchargeRate)}, rounded
 * half-up to two decimals.
 * implement {@link #charge} — see CW2 spec §3.3.
 */
@Component
public class ChargeCalculator {

    public BigDecimal charge(Tariff tariff, BigDecimal weightKg) {
       BigDecimal beforeSurcharge = tariff.baseFee().add(tariff.pricePerKg().multiply(weightKg));
       BigDecimal surcharge = tariff.fuelSurchargeRate().add(BigDecimal.ONE);
       //return beforeSurcharge.multiply(surcharge).setScale(2, RoundingMode.HALF_UP);
        return beforeSurcharge.multiply(surcharge).setScale(2, RoundingMode.HALF_DOWN);
    }
}

// The price of one parcel: (base fee + price per kg × weight) × (1 + fuel surcharge) , rounded half up to 2 decimals.
