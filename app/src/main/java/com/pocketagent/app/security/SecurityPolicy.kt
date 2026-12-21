package com.pocketagent.app.security

import com.pocketagent.app.data.ScreenSnapshot
import com.pocketagent.app.data.UiElement

/**
 * Defense-in-depth policy enforced directly in Kotlin code (never trusting the LLM).
 * Blocks financial/UPI/ATM/banking apps, password managers, authenticators,
 * credential screens, and any custom apps blocked by the user.
 */
object SecurityPolicy {

    private val hardBlockedPackages = setOf(
        // UPI / Payments (India & Global)
        "com.google.android.apps.nbu.paisa.user",
        "com.google.android.apps.nbu.paisa",
        "com.phonepe.app",
        "net.one97.paytm",
        "com.paytm.business",
        "in.org.npci.upiapp",
        "in.amazon.mShop.android.shopping", // contains Amazon Pay wallet/UPI
        "com.dreamplug.androidapp",         // CRED
        "com.mobikwik_new",
        "com.freecharge.android",
        "com.bharatpe.merchant",
        "com.naviapp",
        "com.super.money",
        "com.paypal.android.p2pmobile",
        "com.venmo",
        "com.squareup.cash",
        "com.revolut.revolut",
        "com.transferwise.android",
        "com.google.android.apps.walletnfcrel",
        "com.samsung.android.spay",

        // Major Indian & International Banks / ATM apps
        "com.sbi.lotusintouch",
        "com.sbi.SBIFreedomPlus",
        "com.snapwork.hdfc",
        "com.csam.icici.bank.imobile",
        "com.axis.mobile",
        "com.msf.kbank.mobile",
        "com.kotak.bank",
        "com.canarabank.mobility",
        "com.Version1",                     // PNB One
        "com.bankofbaroda.mconnect",
        "com.infrasoft.uboi",               // Union Bank Vyom
        "com.boi.ua.android",
        "com.idfcfirstbank.optimus",
        "com.fss.indus",
        "com.chase.sig.android",
        "com.infonow.bofa",
        "com.wellsfargo.mobile.android",

        // Investing / Crypto / Wallets
        "com.zerodha.kite3",
        "com.nextbillion.groww",
        "in.upstox.app",
        "com.msf.angelmobile",
        "com.binance.dev",
        "com.coinbase.android",
        "io.metamask",
        "com.wallet.crypto.trustapp",

        // Password Managers, Authenticators & Credential Services
        "com.x8bit.bitwarden",
        "com.onepassword.android",
        "com.lastpass.lpandroid",
        "com.dashlane",
        "keepass2android.keepass2android",
        "com.google.android.apps.authenticator2",
        "com.azure.authenticator",
        "com.authy.authy",
        "com.google.android.gms.credential",
        "com.android.keychain",
        "com.android.credentialmanager"
    )

    private val blockedPackageKeywords = listOf(
        "upi", "gpay", "paisa", "phonepe", "paytm", "paypal", "wallet",
        "bank", "netbank", "atm", "passbook", "yono", "imobile", "bhim",
        "creditcard", "debit", "finserv", "razorpay", "stripe", "cred",
        "bitwarden", "1password", "lastpass", "dashlane", "keepass",
        "password", "passkey", "authenticator", "keychain", "credential",
        "vault", "applock", "crypto", "binance", "coinbase", "metamask"
    )

    private val blockedAppLabelKeywords = listOf(
        "google pay", "gpay", "phonepe", "paytm", "bhim", "amazon pay", "cred",
        "paypal", "wallet", "bank", "banking", "atm", "upi", "passbook", "yono",
        "hdfc", "icici", "sbi", "axis", "kotak", "pnb", "baroda", "canara",
        "password", "bitwarden", "1password", "lastpass", "dashlane", "keepass",
        "authenticator", "authy", "vault", "app lock", "binance", "coinbase",
        "metamask", "zerodha", "groww", "upstox", "angel one"
    )

    private val sensitiveScreenPatterns = listOf(
        "enter upi pin", "upi pin", "enter atm pin", "atm pin", "enter mpin",
        "saved passwords", "password manager", "passwords & accounts",
        "passkeys", "biometric", "fingerprint", "screen lock",
        "enter your password", "confirm your pin", "enter cvv", "card number",
        "recovery phrase", "seed phrase", "two-step verification",
        "security & privacy", "change password", "forgot pin"
    )

    private val sensitiveActionWords = setOf(
        "send", "pay", "buy", "purchase", "order", "checkout", "proceed",
        "delete", "remove", "uninstall", "transfer", "withdraw", "deposit",
        "confirm payment", "place order", "submit", "post", "logout", "log out",
        "reset", "factory reset", "allow", "grant"
    )

    // Regex redactors to stop OTPs, card numbers, PINs, Aadhaar, PAN from ever reaching Gemini
    private val longNumberRegex = Regex("""\b\d{12,19}\b|\b(?:\d{4}[\s-]){2,3}\d{4}\b""")
    private val panRegex = Regex("""\b[A-Z]{5}\d{4}[A-Z]\b""")
    private val otpLineRegex = Regex(
        """(?i)(otp|pin|cvv|mpin|password|passcode|secret|aadhaar|aadhar|account\s*no)[^\n]{0,24}\b\d{3,12}\b"""
    )

    fun isPackageBlocked(packageName: String, userBlockedPackages: Set<String>): Boolean {
        val pkg = packageName.trim().lowercase()
        if (pkg.isEmpty()) return false
        if (userBlockedPackages.any { it.equals(pkg, ignoreCase = true) }) return true
        if (hardBlockedPackages.any { pkg.equals(it, ignoreCase = true) || pkg.startsWith("${it.lowercase()}.") }) {
            return true
        }
        return blockedPackageKeywords.any { kw ->
            pkg.contains(".$kw") || pkg.contains("${kw}.") || pkg.contains("_$kw") || pkg == kw
        }
    }

    fun isAppLaunchBlocked(
        appNameOrPackage: String,
        resolvedPackage: String? = null,
        resolvedLabel: String? = null,
        userBlockedPackages: Set<String>
    ): Boolean {
        if (!resolvedPackage.isNullOrBlank() && isPackageBlocked(resolvedPackage, userBlockedPackages)) {
            return true
        }
        val query = appNameOrPackage.trim().lowercase()
        val label = resolvedLabel?.trim()?.lowercase().orEmpty()
        if (blockedAppLabelKeywords.any { kw -> query.contains(kw) || label.contains(kw) }) {
            return true
        }
        return false
    }

    fun isSensitiveCredentialScreen(snapshot: ScreenSnapshot): String? {
        if (snapshot.elements.any { it.password }) {
            return "password or PIN input field detected"
        }
        val combined = buildString {
            for (el in snapshot.elements) {
                if (el.text.isNotBlank()) append(el.text.lowercase()).append('\n')
                if (el.contentDesc.isNotBlank()) append(el.contentDesc.lowercase()).append('\n')
            }
        }
        return sensitiveScreenPatterns.firstOrNull { pattern -> combined.contains(pattern) }
            ?.let { "sensitive screen detected ($it)" }
    }

    fun redactSensitiveText(input: String, isPassword: Boolean): String {
        if (isPassword) return "[REDACTED_PASSWORD]"
        if (input.isBlank()) return ""
        var out = input
        out = otpLineRegex.replace(out) { m -> "${m.groupValues[1]}: [REDACTED]" }
        out = longNumberRegex.replace(out, "[REDACTED_NUMBER]")
        out = panRegex.replace(out, "[REDACTED_ID]")
        return out
    }

    fun sanitizeElementsForCloud(elements: List<UiElement>): List<UiElement> {
        return elements.map { el ->
            el.copy(
                text = redactSensitiveText(el.text, el.password),
                contentDesc = redactSensitiveText(el.contentDesc, el.password)
            )
        }
    }

    fun requiresUserConfirmation(labelText: String, flaggedSensitive: Boolean): Boolean {
        if (flaggedSensitive) return true
        val norm = labelText.trim().lowercase()
        if (norm.isEmpty()) return false
        return sensitiveActionWords.any { word ->
            norm == word || norm.startsWith("$word ") || norm.contains(" $word ") || norm.endsWith(" $word")
        }
    }

    val protectedCategorySummary = listOf(
        "UPI & Payment Apps (GPay, PhonePe, Paytm, BHIM, Amazon Pay, CRED, PayPal)",
        "Banking & ATM Apps (SBI YONO, HDFC, ICICI, Axis, Kotak, PNB, BOB, etc.)",
        "Password Managers, Authenticators & Keychain",
        "Investments & Crypto Wallets (Zerodha, Groww, Upstox, Binance, MetaMask)",
        "OTP, CVV, PIN, Card Number, Aadhaar & PAN auto-redaction"
    )
}
