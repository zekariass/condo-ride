package com.condoride.api.settlement.api;

import java.time.LocalDate;

import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.platform.web.idempotency.Idempotent;
import com.condoride.api.settlement.application.DriverWallets;
import com.condoride.api.settlement.application.EarningsUse;
import com.condoride.api.settlement.application.WalletViews.Earnings;
import com.condoride.api.settlement.application.WalletViews.EarningsPeriod;
import com.condoride.api.settlement.application.WalletViews.Liability;
import com.condoride.api.settlement.application.WalletViews.LiabilityScope;
import com.condoride.api.settlement.application.WalletViews.Transaction;
import com.condoride.api.settlement.application.WalletViews.Wallet;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** A driver's own money (API specification §2.5, §3.9). */
@Tag(name = "Driver wallet")
@RestController
@RequestMapping("/v1/driver")
@PreAuthorize("hasRole('DRIVER')")
class DriverWalletController {

	private final DriverWallets wallets;

	private final EarningsUse earnings;

	DriverWalletController(DriverWallets wallets, EarningsUse earnings) {
		this.wallets = wallets;
		this.earnings = earnings;
	}

	@Operation(operationId = "getMyWallet",
			summary = "Commission owed, prepaid and earnings balance, and whether passengers can book with cash")
	@GetMapping("/wallet")
	Wallet wallet() {
		return wallets.wallet(CurrentUser.id());
	}

	@Operation(operationId = "payCommissionFromEarnings",
			summary = "Pays as much of the commission owed as the earnings balance allows, the oldest first")
	@PostMapping("/wallet/pay-from-earnings")
	@Idempotent
	Wallet payFromEarnings() {
		earnings.payCommission(CurrentUser.id());
		return wallets.wallet(CurrentUser.id());
	}

	@Operation(operationId = "listMyLiabilities",
			summary = "Commission by ride: OPEN oldest first, which is the order of payment, or CLOSED newest first")
	@GetMapping("/liabilities")
	CursorPage<Liability> liabilities(@RequestParam(defaultValue = "OPEN") LiabilityScope status,
			@RequestParam(required = false) String cursor, @RequestParam(required = false) Integer limit) {
		return wallets.liabilities(CurrentUser.id(), status, cursor, limit);
	}

	@Operation(operationId = "listMyWalletTransactions",
			summary = "What changed the commission owed and the prepaid balance, newest first")
	@GetMapping("/wallet/transactions")
	CursorPage<Transaction> transactions(@RequestParam(required = false) String cursor,
			@RequestParam(required = false) Integer limit) {
		return wallets.transactions(CurrentUser.id(), cursor, limit);
	}

	@Operation(operationId = "getMyEarnings",
			summary = "Fares, commission and trips of the day, week (from Monday) or month with this date in Addis Ababa")
	@GetMapping("/earnings")
	Earnings earnings(@RequestParam EarningsPeriod period,
			@RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate date) {
		return wallets.earnings(CurrentUser.id(), period, date);
	}

}
