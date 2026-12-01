package com.fermapp.api.security

import com.fermapp.api.domain.model.Role
import java.util.EnumSet

/** The role groups of the TypeScript ROLES constant, plus PUBLIC for endpoints without authentication. */
enum class AccessGroup(val roles: Set<Role>) {
    PUBLIC(EnumSet.noneOf(Role::class.java)),
    ALL(EnumSet.of(Role.ADMIN, Role.FARM_MANAGER, Role.OPERATOR, Role.AGRONOMIST)),
    MANAGERS(EnumSet.of(Role.ADMIN, Role.FARM_MANAGER)),
    PLANNERS(EnumSet.of(Role.ADMIN, Role.FARM_MANAGER, Role.AGRONOMIST)),
    FIELD(EnumSet.of(Role.ADMIN, Role.FARM_MANAGER, Role.OPERATOR)),
    ADMIN(EnumSet.of(Role.ADMIN)),
    ;

    fun allows(role: Role): Boolean = role in roles
}
