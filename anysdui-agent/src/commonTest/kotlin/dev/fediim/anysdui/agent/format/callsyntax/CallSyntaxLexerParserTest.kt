package dev.fediim.anysdui.agent.format.callsyntax

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.parser.A2uiParseException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CallSyntaxLexerParserTest {

    @Test
    fun `lexer handles escapes comments raw strings units and bounds`() {
        val tokens =
            CallSyntaxLexer.tokenize(
                """
                // line comment
                Column(Modifier.padding(16.dp).weight(1f)) {
                  /* block comment */
                  Text("Hello\n\"World\"\u0021")
                  Text(${"\"\"\""}raw text${"\"\"\""})
                }
                """
                    .trimIndent()
            )
        assertTrue(
            tokens.any { it.kind == CallTokenKind.STRING && it.lexeme == "Hello\n\"World\"!" }
        )
        assertTrue(tokens.any { it.kind == CallTokenKind.STRING && it.lexeme == "raw text" })
        assertTrue(tokens.any { it.kind == CallTokenKind.NUMBER && it.lexeme == "16" })
        assertTrue(tokens.any { it.kind == CallTokenKind.NUMBER && it.lexeme == "1f" })

        val bounded = AgentLimits(maxBlockChars = 16)
        assertFailsWith<A2uiParseException> {
            CallSyntaxLexer.tokenize("Column { Text(\"too long\") }", bounded)
        }
    }

    @Test
    fun `ast parser handles positional named trailing slots modifier items ThemeScope and literals`() {
        val src =
            """
            ThemeScope(mode = "dark", colors = { primary = { light = "#112233", dark = "#445566" } }) {
              Modal(trigger = { Button("Open", event("open")) }) {
                Column(modifier = Modifier.padding(12.dp).fillMaxWidth()) {
                  items("/rows") {
                    Row { Text(bind("/rows/title")) }
                  }
                  ChoicePicker(options = [{ label = "One", value = "one" }], value = bind("/pick"))
                  role("display", text = "Fallback")
                }
              }
            }
            """
                .trimIndent()
        val file = CallSyntaxAstParser().parse(src)
        assertEquals(1, file.statements.size)
        val root = (file.statements.single() as CallStatement.Expr).call
        assertEquals("ThemeScope", root.name)
        val modal = (root.trailingBlock!!.statements.single() as CallStatement.Expr).call
        assertEquals("Modal", modal.name)
        assertEquals("trigger", modal.args.single().name)
        val col = (modal.trailingBlock!!.statements.single() as CallStatement.Expr).call
        val modArg = col.args.single { it.name == "modifier" }.value as CallValue.ModifierChain
        assertEquals(listOf("padding", "fillMaxWidth"), modArg.ops.map { it.name })
        val itemsCall = (col.trailingBlock!!.statements[0] as CallStatement.Expr).call
        assertEquals("items", itemsCall.name)
        val pickerCall = (col.trailingBlock.statements[1] as CallStatement.Expr).call
        assertIs<CallValue.ListLit>(pickerCall.args[0].value)
    }

    @Test
    fun `ast parser rejects excessive depth and echoed overflow without internal stack details`() {
        val deepLimits = AgentLimits(maxJsonDepth = 3, maxEchoedValueChars = 16)
        val deepSource = "Column { Column { Column { Column { Text(\"deep\") } } } }"
        val err =
            assertFailsWith<A2uiParseException> {
                CallSyntaxAstParser(deepLimits).parse(deepSource)
            }
        assertTrue(err.message!!.contains("maxJsonDepth"))

        val positionalAfterNamed =
            assertFailsWith<A2uiParseException> {
                CallSyntaxAstParser(deepLimits).parse("Text(text = \"hi\", \"extra\")")
            }
        assertTrue(positionalAfterNamed.message!!.contains("Positional"))
    }

    @Test
    fun `lexer and ast parser support string concatenation in args lists maps and reject invalid plus positions`() {
        val tokens = CallSyntaxLexer.tokenize("""Text("Hi " + bind("/user/name") + "!", 1e+5)""")
        assertEquals(2, tokens.count { it.kind == CallTokenKind.PLUS })
        assertTrue(tokens.any { it.kind == CallTokenKind.NUMBER && it.lexeme == "1e+5" })

        val src =
            """
            Column {
              Text(
                "Hi " +
                bind("/user/name") +
                "!"
              )
              Picker(
                items = ["a" + "b", "c" + bind("/x")],
                meta = { label = "k" + bind("/v") }
              )
            }
            """
                .trimIndent()
        val file = CallSyntaxAstParser().parse(src)
        val col = (file.statements.single() as CallStatement.Expr).call
        val textCall = (col.trailingBlock!!.statements[0] as CallStatement.Expr).call
        val textConcat = assertIs<CallValue.Concat>(textCall.args.single().value)
        assertEquals(3, textConcat.parts.size)
        val picker = (col.trailingBlock.statements[1] as CallStatement.Expr).call
        val listLit = assertIs<CallValue.ListLit>(picker.args[0].value)
        assertIs<CallValue.Concat>(listLit.items[0])
        assertIs<CallValue.Concat>(listLit.items[1])
        val mapLit = assertIs<CallValue.MapLit>(picker.args[1].value)
        assertIs<CallValue.Concat>(mapLit.entries.single().second)

        // Leading, dangling RHS, double '+', and statement-level '+' must fail
        assertFailsWith<A2uiParseException> { CallSyntaxAstParser().parse("""Text(+ "a")""") }
        assertFailsWith<A2uiParseException> { CallSyntaxAstParser().parse("""Text("a" + )""") }
        assertFailsWith<A2uiParseException> { CallSyntaxAstParser().parse("""Text("a" + + "b")""") }
        assertFailsWith<A2uiParseException> {
            CallSyntaxAstParser().parse("""Text("a") + Text("b")""")
        }
    }
}
