package dev.fediim.anysdui.agent.format.tsx

internal sealed interface TsxValue {
    data class Str(val value: String) : TsxValue

    data class Num(val value: Double, val raw: String) : TsxValue

    data class Bool(val value: Boolean) : TsxValue

    data object NullVal : TsxValue

    data class Arr(
        val items: List<TsxValue>,
        val maxDepth: Int = 1,
        val nodeCount: Int = 1,
    ) : TsxValue

    data class Obj(
        val entries: Map<String, TsxValue>,
        val maxDepth: Int = 1,
        val nodeCount: Int = 1,
    ) : TsxValue

    data class DataRef(val path: String) : TsxValue

    data class ItemFieldRef(val paramName: String, val pathSegments: List<String>) : TsxValue

    data class IndexRef(val paramName: String) : TsxValue

    data class MapTemplate(
        val path: String,
        val itemParam: String,
        val indexParam: String?,
        val body: TsxElement,
    ) : TsxValue
}

internal sealed interface TsxNode

internal class TsxElement(
    val tag: String,
    val attrs: Map<String, TsxValue>,
    val children: MutableList<TsxNode> = ArrayList(),
) : TsxNode

internal class TsxFragment(val children: MutableList<TsxNode> = ArrayList()) : TsxNode

internal class TsxText(val text: String) : TsxNode

internal class TsxExprChild(val value: TsxValue) : TsxNode

internal class TsxDocument(val consts: Map<String, TsxValue>, val root: TsxNode)

internal fun flattenTsxNodes(nodes: List<TsxNode>): List<TsxNode> {
    if (nodes.none { it is TsxFragment }) return nodes
    val out = ArrayList<TsxNode>(nodes.size)
    val stack = ArrayDeque<TsxNode>()
    for (i in nodes.indices.reversed()) stack.addLast(nodes[i])
    while (stack.isNotEmpty()) {
        when (val n = stack.removeLast()) {
            is TsxFragment -> for (i in n.children.indices.reversed()) stack.addLast(n.children[i])
            else -> out += n
        }
    }
    return out
}
