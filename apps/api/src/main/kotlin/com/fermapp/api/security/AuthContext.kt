package com.fermapp.api.security

import com.fermapp.api.domain.model.Role
import java.util.UUID

/** Who is calling: the user, the active farm and the user's role in that farm (from the access token). */
@JvmRecord
data class AuthContext(val userId: UUID, val farmId: UUID, val role: Role) {

    fun `is`(candidate: Role): Boolean = role == candidate
}
