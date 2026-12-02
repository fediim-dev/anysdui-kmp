package dev.fediim.anysdui.validation

/**
 * Marks a declaration that AnySDUI's own modules share with each other and that is not API for a
 * host: it can change or disappear in any release without notice or a migration path.
 *
 * The modules of this repository that use a marked declaration opt in for the whole module in their
 * build files. [Anti-Pattern] Do not opt in from a host application or a catalog of your own:
 * nothing marked is kept stable.
 */
@RequiresOptIn(
    level = RequiresOptIn.Level.ERROR,
    message =
        "This declaration is shared between AnySDUI's own modules. It is not host API and can change or disappear without notice.",
)
@Retention(AnnotationRetention.BINARY)
@Target(
    AnnotationTarget.CLASS,
    AnnotationTarget.FUNCTION,
    AnnotationTarget.PROPERTY,
    AnnotationTarget.CONSTRUCTOR,
    AnnotationTarget.TYPEALIAS,
)
annotation class AnysduiInternalApi
