package uk.edge.donations.core.format

import java.text.NumberFormat
import java.util.Locale

object CurrencyFormatter {
    private val formatter = NumberFormat.getCurrencyInstance(Locale.UK)

    fun formatMinor(amountMinor: Long): String = formatter.format(amountMinor / 100.0)

    fun formatMinorCompact(amountMinor: Long): String {
        return if (amountMinor % 100L == 0L) {
            "£${amountMinor / 100L}"
        } else {
            formatMinor(amountMinor)
        }
    }
}
