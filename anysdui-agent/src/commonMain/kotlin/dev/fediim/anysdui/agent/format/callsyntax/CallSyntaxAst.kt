package dev.fediim.anysdui.agent.format.callsyntax

internal const val CALL_SYNTAX_OPEN_TAG: String = "<a2ui-call>"
internal const val CALL_SYNTAX_CLOSE_TAG: String = "</a2ui-call>"

/**
 * Options configuring how Compose-style call syntax compiles to Nested Structure IR and A2UI v1.0
 * wire messages.
 *
 * [Invariant] Explicit [surfaceId] and [catalogId] override any header attributes or `Surface(...)`
 * arguments in parsed source so callers control surface identity during server or partial
 * compilation.
 *
 * reversible · confirm at the tag gate
 *
 * @property surfaceId explicit surface identifier to stamp onto the compiled surface, or `null` to
 *   read from source (`Surface(...)` / `<a2ui-call surface="...">`) or fall back to `"main"`.
 * @property catalogId explicit catalog identifier to bind unqualified components against, or `null`
 *   to read from source or fall back to the first catalog passed to the compiler.
 */
data class CallSyntaxOptions(
    val surfaceId: String? = null,
    val catalogId: String? = null,
)

internal enum class CallTokenKind {
    IDENT,
    STRING,
    NUMBER,
    LPAREN,
    RPAREN,
    LBRACE,
    RBRACE,
    LBRACKET,
    RBRACKET,
    COMMA,
    COLON,
    EQ,
    DOT,
    PLUS,
    SEMI,
    NEWLINE,
    EOF,
}

internal data class CallToken(
    val kind: CallTokenKind,
    val lexeme: String,
    val offset: Int,
)

internal data class CallFile(
    val statements: List<CallStatement>,
    val headerSurfaceId: String? = null,
    val headerCatalogId: String? = null,
)

internal sealed interface CallStatement {
    data class Expr(val call: CallExpr) : CallStatement
}

internal data class CallExpr(
    val name: String,
    val args: List<CallArg>,
    val trailingBlock: CallValue.Block? = null,
    val offset: Int = 0,
)

internal data class CallArg(
    val name: String?,
    val value: CallValue,
)

internal data class ModifierOpCall(
    val name: String,
    val args: List<CallArg>,
)

internal sealed interface CallValue {
    data class Str(val value: String) : CallValue

    data class Num(
        val raw: String,
        val isInteger: Boolean,
        val longValue: Long?,
        val doubleValue: Double?,
    ) : CallValue

    data class Bool(val value: Boolean) : CallValue

    data object NullVal : CallValue

    data class Ident(val parts: List<String>) : CallValue {
        val fullName: String
            get() = parts.joinToString(".")

        val leafName: String
            get() = parts.last()
    }

    data class Call(val expr: CallExpr) : CallValue

    data class Block(val statements: List<CallStatement>) : CallValue

    data class ListLit(val items: List<CallValue>) : CallValue

    data class MapLit(val entries: List<Pair<String, CallValue>>) : CallValue

    data class ModifierChain(val ops: List<ModifierOpCall>) : CallValue

    data class Concat(val parts: List<CallValue>) : CallValue
}
