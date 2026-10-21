package com.plata.common.logging;

/**
 * Keys under which request-scoped context is published to the logging MDC.
 *
 * <p>Every key here becomes a top-level field in the structured log output, so the set is kept
 * deliberately small: these are the fields worth filtering and grouping on in a log search.
 */
public final class MdcKeys {

    /** Identifies a single inbound request across every log line it produces. */
    public static final String CORRELATION_ID = "correlationId";

    /** The authenticated customer, where the request carries a valid access token. */
    public static final String CUSTOMER_ID = "customerId";

    private MdcKeys() {
    }
}
