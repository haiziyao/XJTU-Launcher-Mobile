package cn.xjtu.launcher.data

import org.json.JSONObject

// Called inside CampusTools' operation and booking locks. Never re-submit the reservation.
internal suspend fun checkInAfterBooking(
    booked: JSONObject, send: suspend (JSONObject) -> JSONObject
): JSONObject {
    fun JSONObject.okData() = if (optString("status") == "ok") optJSONObject("data") else null
    val data = booked.okData() ?: return booked
    if (data.optString("result") != "booked") return booked
    val ticket = data.optJSONObject("ticket") ?: return booked
    fun matches(other: JSONObject?) = other != null && listOf("area", "seat").all {
        ticket.optString(it).isNotBlank() && other.optString(it) == ticket.optString(it)
    }
    fun outcome(state: String): JSONObject {
        data.put("autoCheckin", state)
        return booked
    }
    val actions = ticket.optJSONArray("actions")
    if (actions == null || (0 until actions.length()).none { actions.optString(it) == "checkin" }) {
        return outcome("unavailable")
    }
    val draft = send(JSONObject().put("action", "prepareCheckin")).okData()
    if (draft == null || !matches(draft) || draft.optString("operation") != "checkin" ||
        draft.optLong("token", -1) <= 0) return outcome("unverified")
    val result = send(JSONObject().put("action", "confirm").put("confirmed", true)
        .put("token", draft.getLong("token"))).okData()
    if (result?.optString("result") == "rejected") {
        data.put("checkinReason", result.optString("reason"))
        return outcome("rejected")
    }
    val updated = result?.optJSONObject("ticket")
    if (result?.optString("result") != "refreshed" || result.optString("operation") != "checkin" ||
        !matches(updated)) return outcome("unverified")
    data.put("ticket", updated)
    return outcome("verified")
}
