package com.prem.callarchive.data.model

/** Call type codes mirror android.provider.CallLog.Calls: 1=incoming, 2=outgoing, 3=missed. */
enum class CallFilter(val callType: Int?) {
    ALL(null),
    MISSED(3),
    INCOMING(1),
    OUTGOING(2),
    HAS_NOTES(null)
}
