package com.altercall.testing

import android.content.Intent
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.telecom.Call
import android.telecom.DisconnectCause
import android.telecom.InCallService
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import java.lang.reflect.Proxy

/**
 * The Telecom side of an in-call service. It binds the real service and passes it real [Call]s through Android's own
 * IInCallService, and does what the service asks for (answer, hold, reject, hang up) the way Telecom would. Those
 * classes are hidden from the SDK, so they are reached by name.
 */
class FakeTelecom(private val service: InCallService) {

    /** What the service asked Telecom to do, in order: "answer", "reject", "disconnect", "hold", "unhold". */
    val asked = mutableListOf<String>()

    private val loader = service.javaClass.classLoader!!
    private val binder: IBinder = service.onBind(Intent())!!
    private val adapterType = Class.forName("com.android.internal.telecom.IInCallAdapter", false, loader)
    private val parcelableCall = Class.forName("android.telecom.ParcelableCall", false, loader)
    private val builderType = Class.forName("android.telecom.ParcelableCall\$ParcelableCallBuilder", false, loader)
    private val onMain = android.os.Handler(android.os.Looper.getMainLooper())

    private class Line(val number: String?, val direction: Int) { var state = 0; var connectedAt = 0L; var cause: DisconnectCause? = null }
    private val lines = LinkedHashMap<String, Line>()

    init {
        val adapter = Proxy.newProxyInstance(loader, arrayOf(adapterType)) { proxy, m, args ->
            when (m.name) {
                "asBinder" -> Binder()
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.get(0)
                "toString" -> "FakeTelecom"
                "answerCall" -> { ask("answer"); move(args[0] as String, Call.STATE_ACTIVE) }
                "rejectCall", "rejectCallWithReason" -> { ask("reject"); end(args[0] as String, DisconnectCause.REJECTED) }
                "disconnectCall" -> { ask("disconnect"); end(args[0] as String, DisconnectCause.LOCAL) }
                "holdCall" -> { ask("hold"); move(args[0] as String, Call.STATE_HOLDING) }
                "unholdCall" -> { ask("unhold"); move(args[0] as String, Call.STATE_ACTIVE) }
                else -> null
            }
        }
        call("setInCallAdapter", adapterType, adapter)
    }

    private fun ask(what: String): Any? { asked += what; return null }

    /** A call arrives and rings. Returns its id. */
    fun incoming(number: String?): String = add(number, Call.STATE_RINGING, Call.Details.DIRECTION_INCOMING)

    /** The user has placed a call and it is connected. */
    fun outgoing(number: String): String = add(number, Call.STATE_ACTIVE, Call.Details.DIRECTION_OUTGOING)

    private fun add(number: String?, state: Int, direction: Int): String {
        val id = "TC@${lines.size + 1}"
        lines[id] = Line(number, direction).also { it.state = state; if (state == Call.STATE_ACTIVE) it.connectedAt = System.currentTimeMillis() }
        call("addCall", parcelableCall, parcel(id))
        return id
    }

    /** Telecom reports state changes later, never from inside the service's own request. */
    private fun move(id: String, state: Int): Any? {
        onMain.post {
            val l = lines.getValue(id)
            if (l.state == Call.STATE_DISCONNECTED) return@post
            l.state = state
            if (state == Call.STATE_ACTIVE && l.connectedAt == 0L) l.connectedAt = System.currentTimeMillis()
            call("updateCall", parcelableCall, parcel(id))
        }
        return null
    }

    private fun end(id: String, cause: Int): Any? { onMain.post { hangUp(id, cause) }; return null }

    /** The other side hangs up. */
    fun hangUp(id: String, cause: Int = DisconnectCause.REMOTE) {
        val l = lines.getValue(id)
        if (l.state == Call.STATE_DISCONNECTED) return
        l.state = Call.STATE_DISCONNECTED; l.cause = DisconnectCause(cause)
        call("updateCall", parcelableCall, parcel(id))
    }

    fun state(id: String) = lines.getValue(id).state

    private fun parcel(id: String): Any {
        val l = lines.getValue(id)
        val b = builderType.getDeclaredConstructor().newInstance()
        fun set(name: String, type: Class<*>, value: Any?) { builderType.getMethod(name, type).invoke(b, value) }
        val int = Int::class.javaPrimitiveType!!; val long = Long::class.javaPrimitiveType!!
        set("setId", String::class.java, id)
        set("setState", int, l.state)
        set("setDisconnectCause", DisconnectCause::class.java, l.cause ?: DisconnectCause(DisconnectCause.UNKNOWN))
        set("setCannedSmsResponses", List::class.java, emptyList<String>())
        set("setCapabilities", int, Call.Details.CAPABILITY_HOLD or Call.Details.CAPABILITY_MUTE)
        set("setConnectTimeMillis", long, l.connectedAt)
        set("setHandle", Uri::class.java, l.number?.let { Uri.fromParts("tel", it, null) })
        set("setHandlePresentation", int, if (l.number == null) TelecomManager.PRESENTATION_RESTRICTED else TelecomManager.PRESENTATION_ALLOWED)
        set("setCallerDisplayNamePresentation", int, TelecomManager.PRESENTATION_UNKNOWN)
        set("setAccountHandle", PhoneAccountHandle::class.java, null)
        set("setChildCallIds", List::class.java, emptyList<String>())
        set("setConferenceableCallIds", List::class.java, emptyList<String>())
        set("setIntentExtras", Bundle::class.java, Bundle())
        set("setExtras", Bundle::class.java, Bundle())
        set("setCreationTimeMillis", long, System.currentTimeMillis())
        set("setCallDirection", int, l.direction)
        return builderType.getMethod("createParcelableCall").invoke(b)!!
    }

    private fun call(name: String, type: Class<*>, value: Any) {
        binder.javaClass.getMethod(name, type).apply { isAccessible = true }.invoke(binder, value)
    }
}
