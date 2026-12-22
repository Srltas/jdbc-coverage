package com.jdbccoverage.model

import com.fasterxml.jackson.annotation.JsonIgnore

/**
 * Represents a JDBC interface method from the specification.
 *
 * @property interfaceName Fully qualified interface name (e.g., "java.sql.Connection")
 * @property methodName Method name (e.g., "setSchema")
 * @property parameterTypes Ordered list of parameter types (e.g., ["String"])
 * @property returnType Return type (e.g., "void")
 * @property jdbcVersion JDBC version that introduced this method
 * @property fixedAnswer spec-3 trait: the method asks for a fixed property of the product
 *     or driver, so answering with a constant implements it. Classification only; not serialized.
 * @property jdkDefault spec-3 trait: the JDK's default declaration of the method (signature
 *     and body), or null when the interface has none. Classification only; not serialized.
 */
data class MethodSignature(
    val interfaceName: String,
    val methodName: String,
    val parameterTypes: List<String>,
    val returnType: String,
    val jdbcVersion: JdbcVersion,
    @get:JsonIgnore val fixedAnswer: Boolean = false,
    @get:JsonIgnore val jdkDefault: String? = null,
) {
    /** Short display name: "Connection.setSchema(String)" */
    val displayName: String
        get() {
            val simpleName = interfaceName.substringAfterLast('.')
            val params = parameterTypes.joinToString(", ")
            return "$simpleName.$methodName($params)"
        }

    /** Unique key for matching: "methodName(type1,type2)" */
    val matchKey: String
        get() = "$methodName(${parameterTypes.joinToString(",")})"
}
