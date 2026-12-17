package com.walletplatform.wallet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.walletplatform.wallet.domain.Wallet;
import com.walletplatform.wallet.exception.InsufficientFundsException;

class WalletTest {

    private static BigDecimal money(String value) {
        return new BigDecimal(value);
    }

    private static Wallet walletWith(String balance) {
        Wallet wallet = new Wallet(1L);
        wallet.credit(money(balance));
        return wallet;
    }

    @Test
    @DisplayName("A new wallet is active with a zero balance")
    void newWalletStartsEmpty() {
        Wallet wallet = new Wallet(1L);

        assertThat(wallet.getBalance()).isEqualByComparingTo("0");
        assertThat(wallet.isActive()).isTrue();
        assertThat(wallet.isSystemAccount()).isFalse();
    }

    @Test
    @DisplayName("Credit adds to the balance")
    void creditIncreasesBalance() {
        assertThat(walletWith("100.00").getBalance()).isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("Debit subtracts from the balance")
    void debitDecreasesBalance() {
        Wallet wallet = walletWith("100.00");

        wallet.debit(money("30.50"));

        assertThat(wallet.getBalance()).isEqualByComparingTo("69.50");
    }

    @Test
    @DisplayName("Debiting the exact balance is allowed")
    void debitExactBalance() {
        Wallet wallet = walletWith("50.00");

        wallet.debit(money("50.00"));

        assertThat(wallet.getBalance()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("Overdraft is rejected and the balance is unchanged")
    void overdraftIsRejected() {
        Wallet wallet = walletWith("50.00");

        assertThatThrownBy(() -> wallet.debit(money("50.01")))
                .isInstanceOf(InsufficientFundsException.class);
        assertThat(wallet.getBalance()).isEqualByComparingTo("50.00");
    }

    @ParameterizedTest
    @ValueSource(strings = { "0", "-5.00" })
    @DisplayName("Zero and negative amounts are rejected")
    void nonPositiveAmountsAreRejected(String amount) {
        Wallet wallet = walletWith("100.00");

        assertThatThrownBy(() -> wallet.credit(money(amount))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> wallet.debit(money(amount))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("More than two decimal places is rejected")
    void tooManyDecimalPlacesAreRejected() {
        Wallet wallet = walletWith("100.00");

        assertThatThrownBy(() -> wallet.credit(money("10.001"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("A null amount is rejected")
    void nullAmountIsRejected() {
        Wallet wallet = walletWith("100.00");

        assertThatThrownBy(() -> wallet.debit(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("A frozen wallet can neither send nor receive")
    void frozenWalletIsLocked() {
        Wallet wallet = walletWith("100.00");
        wallet.freeze();

        assertThatThrownBy(() -> wallet.credit(money("10.00"))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> wallet.debit(money("10.00"))).isInstanceOf(IllegalStateException.class);
        assertThat(wallet.getBalance()).isEqualByComparingTo("100.00");
    }
}