package dev.ninetwofive.claimmarket.economy;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.ninetwofive.banking.api.TransactionResult;
import dev.ninetwofive.banking.api.TransactionStatus;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class BankingEconomyGatewayTest {

    private static EconomyResult.Status map(TransactionStatus status) {
        return BankingEconomyGateway.result(new TransactionResult(status, BigDecimal.ONE, BigDecimal.TEN)).status();
    }

    @Test
    void mapsEveryBankingStatus() {
        assertEquals(EconomyResult.Status.SUCCESS, map(TransactionStatus.SUCCESS));
        assertEquals(EconomyResult.Status.INSUFFICIENT_FUNDS, map(TransactionStatus.INSUFFICIENT_FUNDS));
        assertEquals(EconomyResult.Status.UNAVAILABLE, map(TransactionStatus.UNAVAILABLE));
        assertEquals(EconomyResult.Status.FAILED, map(TransactionStatus.BALANCE_LIMIT));
        assertEquals(EconomyResult.Status.FAILED, map(TransactionStatus.INVALID_AMOUNT));
        assertEquals(EconomyResult.Status.FAILED, map(TransactionStatus.SAME_ACCOUNT));
    }
}
