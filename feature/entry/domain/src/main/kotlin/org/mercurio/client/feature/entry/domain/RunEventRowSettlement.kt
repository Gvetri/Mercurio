package org.mercurio.client.feature.entry.domain

/**
 * The one settlement path of the run-event row family.
 *
 * A Run that reached its end settles every row still open as ended without a result, whatever the
 * row draws. A list with nothing open comes back as the same instance, so a later tick changes no
 * field and a replayed event cannot reopen a row that already settled.
 */
internal object RunEventRowSettlement {
    fun <T> settleOpen(
        rows: List<T>,
        isOpen: (T) -> Boolean,
        settle: (T) -> T,
    ): List<T> =
        if (rows.none(isOpen)) {
            rows
        } else {
            rows.map { row -> if (isOpen(row)) settle(row) else row }
        }
}
