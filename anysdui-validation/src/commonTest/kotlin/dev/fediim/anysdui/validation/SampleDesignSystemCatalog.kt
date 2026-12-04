package dev.fediim.anysdui.validation

/**
 * Snapshot of contract/catalogs/sample-designsystem-catalog.json from before the v1.0 catalog
 * format (MIG-05), for cross-platform commonTest verification of component validation.
 *
 * [Invariant] Not kept byte-identical with the vendored catalog: it still has the pre-v1.0
 * `callableFrom` keys, which [CatalogValidator] ignores. Tests that need the current catalog read
 * the vendored file on the JVM (`VendoredCatalogValidationTest`).
 */
internal val SAMPLE_DESIGNSYSTEM_CATALOG_JSON =
    """
    {
        "${'$'}defs": {
            "anyComponent": {
                "oneOf": [
                    {
                        "${'$'}ref": "#/components/DsButton"
                    },
                    {
                        "${'$'}ref": "#/components/DsCard"
                    },
                    {
                        "${'$'}ref": "#/components/DsColumn"
                    },
                    {
                        "${'$'}ref": "#/components/DsIcon"
                    },
                    {
                        "${'$'}ref": "#/components/DsRow"
                    },
                    {
                        "${'$'}ref": "#/components/DsText"
                    },
                    {
                        "${'$'}ref": "#/components/DsTextField"
                    }
                ]
            },
            "anyFunction": {
                "oneOf": [
                    {
                        "${'$'}ref": "#/functions/formatString"
                    },
                    {
                        "${'$'}ref": "#/functions/setTheme"
                    },
                    {
                        "${'$'}ref": "#/functions/setThemeMode"
                    }
                ]
            }
        },
        "${'$'}schema": "https://json-schema.org/draft/2020-12/schema",
        "catalogId": "urn:anysdui:sample-designsystem:1.0.0",
        "components": {
            "DsButton": {
                "allOf": [
                    {
                        "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/ComponentCommon"
                    },
                    {
                        "properties": {
                            "component": {
                                "const": "DsButton"
                            },
                            "content": {
                                "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/ChildList",
                                "description": "Composable content rendered inside the button row.",
                                "x-scope": "RowScope"
                            },
                            "enabled": {
                                "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/DynamicBoolean",
                                "default": true,
                                "description": "Whether the button responds to user interaction.",
                                "x-default": "true"
                            },
                            "loading": {
                                "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/DynamicBoolean",
                                "default": false,
                                "description": "Whether the button is in a loading state, suppressing click interactions.",
                                "x-default": "false"
                            },
                            "modifier": {
                                "${'$'}ref": "anysdui_types.sample-designsystem.json#/${'$'}defs/ModifierOps",
                                "description": "Layout modifiers applied to the button container."
                            },
                            "onClick": {
                                "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/Action",
                                "description": "Action callback triggered when the button is clicked."
                            },
                            "variant": {
                                "default": "primary",
                                "description": "Visual style variant determining background and content colors.",
                                "enum": [
                                    "primary",
                                    "secondary",
                                    "ghost"
                                ],
                                "x-default": "DsButtonVariant.Primary",
                                "x-enumDescriptions": {
                                    "ghost": "Transparent button showing text and/or icon in primary color.",
                                    "primary": "Filled button using the primary theme color.",
                                    "secondary": "Filled button using the accent theme color."
                                }
                            }
                        },
                        "required": [
                            "component",
                            "content",
                            "onClick"
                        ]
                    }
                ],
                "description": "Standard button component for the AnySDUI Design System.\n\nExposes options for variants, enabled state, custom click actions, and content slot.",
                "type": "object",
                "unevaluatedProperties": false,
                "x-stateSupport": [
                    "disabled",
                    "focused",
                    "hovered",
                    "loading",
                    "pressed"
                ]
            },
            "DsCard": {
                "allOf": [
                    {
                        "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/ComponentCommon"
                    },
                    {
                        "properties": {
                            "component": {
                                "const": "DsCard"
                            },
                            "containerColor": {
                                "${'$'}ref": "anysdui_types.sample-designsystem.json#/${'$'}defs/ColorRef",
                                "default": {
                                    "type": "color",
                                    "value": "surface"
                                },
                                "description": "Background color of the card container, defaulting to theme surface color.",
                                "x-default": "DsTheme.colors.surface"
                            },
                            "content": {
                                "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/ChildList",
                                "description": "Composable children displayed in a vertical column inside the card.",
                                "x-scope": "ColumnScope"
                            },
                            "contentColor": {
                                "${'$'}ref": "anysdui_types.sample-designsystem.json#/${'$'}defs/ColorRef",
                                "default": {
                                    "type": "color",
                                    "value": "onSurface"
                                },
                                "description": "Preferred content and text color within the card, defaulting to theme onSurface color.",
                                "x-default": "DsTheme.colors.onSurface"
                            },
                            "modifier": {
                                "${'$'}ref": "anysdui_types.sample-designsystem.json#/${'$'}defs/ModifierOps",
                                "description": "Layout modifiers applied to the card container."
                            }
                        },
                        "required": [
                            "component",
                            "content"
                        ]
                    }
                ],
                "description": "Standard card component for the AnySDUI Design System.\n\nProvides a bounded content container styled with the surface theme tokens.",
                "type": "object",
                "unevaluatedProperties": false,
                "x-antiPatterns": [
                    "Do not colour a card with a `background` modifier op — the card's own surface is drawn over it, leaving colour visible only in the corners its shape cuts away."
                ],
                "x-invariants": [
                    "An omitted or unresolvable `containerColor` resolves to `DsTheme.colors.surface` and an omitted or unresolvable `contentColor` to `DsTheme.colors.onSurface`, so a payload that sets neither renders exactly as it did before either parameter existed."
                ]
            },
            "DsColumn": {
                "allOf": [
                    {
                        "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/ComponentCommon"
                    },
                    {
                        "properties": {
                            "component": {
                                "const": "DsColumn"
                            },
                            "content": {
                                "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/ChildList",
                                "description": "Composable children displayed sequentially from top to bottom.",
                                "x-scope": "ColumnScope"
                            },
                            "horizontalAlignment": {
                                "default": "start",
                                "description": "Horizontal alignment of children within the column cross-axis.",
                                "enum": [
                                    "start",
                                    "centerHorizontally",
                                    "end"
                                ],
                                "x-default": "SduiHorizontalAlignment.Start"
                            },
                            "modifier": {
                                "${'$'}ref": "anysdui_types.sample-designsystem.json#/${'$'}defs/ModifierOps",
                                "description": "Layout modifiers applied to the column."
                            },
                            "spacing": {
                                "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/DynamicNumber",
                                "default": 8,
                                "description": "Space in dp between adjacent children in the column.",
                                "x-default": "8"
                            },
                            "verticalArrangement": {
                                "default": "top",
                                "description": "Vertical arrangement strategy for positioning children.",
                                "enum": [
                                    "top",
                                    "center",
                                    "bottom",
                                    "spaceBetween",
                                    "spaceAround",
                                    "spaceEvenly"
                                ],
                                "x-default": "SduiVerticalArrangement.Top"
                            }
                        },
                        "required": [
                            "component",
                            "content"
                        ]
                    }
                ],
                "description": "Standard vertical layout column for the AnySDUI Design System.\n\nPositions children vertically and applies spacing between them.",
                "type": "object",
                "unevaluatedProperties": false
            },
            "DsIcon": {
                "allOf": [
                    {
                        "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/ComponentCommon"
                    },
                    {
                        "properties": {
                            "component": {
                                "const": "DsIcon"
                            },
                            "icon": {
                                "${'$'}ref": "anysdui_types.sample-designsystem.json#/${'$'}defs/IconRef",
                                "description": "Vector graphic icon asset to render from the design system icon tokens."
                            },
                            "modifier": {
                                "${'$'}ref": "anysdui_types.sample-designsystem.json#/${'$'}defs/ModifierOps",
                                "description": "Layout modifiers applied to the icon."
                            },
                            "size": {
                                "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/DynamicNumber",
                                "default": 24,
                                "description": "Dimensions in dp for width and height of the icon.",
                                "x-default": "24"
                            },
                            "tint": {
                                "${'$'}ref": "anysdui_types.sample-designsystem.json#/${'$'}defs/ColorRef",
                                "default": {
                                    "type": "color",
                                    "value": "onSurface"
                                },
                                "description": "Color tint applied to the icon vector, defaulting to theme onSurface color.",
                                "x-default": "DsTheme.colors.onSurface"
                            }
                        },
                        "required": [
                            "component",
                            "icon"
                        ]
                    }
                ],
                "description": "Standard icon container for the AnySDUI Design System.\n\nRenders an ImageVector at the specified dp size and applies the semantic tint.",
                "type": "object",
                "unevaluatedProperties": false
            },
            "DsRow": {
                "allOf": [
                    {
                        "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/ComponentCommon"
                    },
                    {
                        "properties": {
                            "component": {
                                "const": "DsRow"
                            },
                            "content": {
                                "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/ChildList",
                                "description": "Composable slot for the row's children.",
                                "x-scope": "RowScope"
                            },
                            "horizontalArrangement": {
                                "default": "start",
                                "description": "Horizontal arrangement of children.",
                                "enum": [
                                    "start",
                                    "center",
                                    "end",
                                    "spaceBetween",
                                    "spaceAround",
                                    "spaceEvenly"
                                ],
                                "x-default": "SduiHorizontalArrangement.Start"
                            },
                            "modifier": {
                                "${'$'}ref": "anysdui_types.sample-designsystem.json#/${'$'}defs/ModifierOps",
                                "description": "Layout and styling modifiers to apply to the row."
                            },
                            "spacing": {
                                "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/DynamicNumber",
                                "default": 8,
                                "description": "Spacing in dp between adjacent children.",
                                "x-default": "8"
                            },
                            "verticalAlignment": {
                                "default": "top",
                                "description": "Vertical alignment of children within the row.",
                                "enum": [
                                    "top",
                                    "centerVertically",
                                    "bottom"
                                ],
                                "x-default": "SduiVerticalAlignment.Top"
                            }
                        },
                        "required": [
                            "component",
                            "content"
                        ]
                    }
                ],
                "description": "Standard horizontal layout row for the AnySDUI Design System.\n\nPositions children horizontally and applies spacing between them.",
                "type": "object",
                "unevaluatedProperties": false
            },
            "DsText": {
                "allOf": [
                    {
                        "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/ComponentCommon"
                    },
                    {
                        "properties": {
                            "color": {
                                "${'$'}ref": "anysdui_types.sample-designsystem.json#/${'$'}defs/ColorRef",
                                "default": {
                                    "type": "color",
                                    "value": "onSurface"
                                },
                                "description": "Color token to render the text with.",
                                "x-default": "DsTheme.colors.onSurface"
                            },
                            "component": {
                                "const": "DsText"
                            },
                            "modifier": {
                                "${'$'}ref": "anysdui_types.sample-designsystem.json#/${'$'}defs/ModifierOps",
                                "description": "Layout and styling modifiers to apply to the text."
                            },
                            "style": {
                                "${'$'}ref": "anysdui_types.sample-designsystem.json#/${'$'}defs/TypographyRef",
                                "default": {
                                    "type": "typography",
                                    "value": "body"
                                },
                                "description": "Typography style token to apply.",
                                "x-default": "DsTheme.typography.body"
                            },
                            "text": {
                                "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/DynamicString",
                                "description": "The text content to display."
                            }
                        },
                        "required": [
                            "component",
                            "text"
                        ]
                    }
                ],
                "description": "Standard text component for the AnySDUI Design System.\n\nRenders read-only text styled using the system's typography and color tokens.",
                "type": "object",
                "unevaluatedProperties": false
            },
            "DsTextField": {
                "allOf": [
                    {
                        "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/ComponentCommon"
                    },
                    {
                        "properties": {
                            "component": {
                                "const": "DsTextField"
                            },
                            "enabled": {
                                "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/DynamicBoolean",
                                "default": true,
                                "description": "Whether the input field is interactive.",
                                "x-default": "true"
                            },
                            "label": {
                                "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/DynamicString",
                                "description": "Text label displayed above the input field."
                            },
                            "modifier": {
                                "${'$'}ref": "anysdui_types.sample-designsystem.json#/${'$'}defs/ModifierOps",
                                "description": "Layout and styling modifiers to apply to the container."
                            },
                            "placeholder": {
                                "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/DynamicString",
                                "default": "",
                                "description": "Hint text displayed when the input field is empty.",
                                "x-default": "\"\""
                            },
                            "readOnly": {
                                "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/DynamicBoolean",
                                "default": false,
                                "description": "Whether the input field is read-only and non-editable.",
                                "x-default": "false"
                            },
                            "value": {
                                "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/DynamicString",
                                "description": "Current text value of the input field.",
                                "x-twoWay": true
                            }
                        },
                        "required": [
                            "component",
                            "label",
                            "value"
                        ]
                    }
                ],
                "description": "Standard text input field for the AnySDUI Design System.\n\nRenders a label above the text box, with support for placeholders, enabled state, and state-hoisted value change notification.",
                "type": "object",
                "unevaluatedProperties": false,
                "x-stateSupport": [
                    "disabled",
                    "focused",
                    "hovered",
                    "pressed",
                    "readOnly"
                ]
            }
        },
        "description": "A standard Compose Multiplatform design system catalog for Server-Driven UI.",
        "functions": {
            "formatString": {
                "callableFrom": "rendererOnly",
                "description": "Performs string formatting and variable interpolation (e.g. ${'$'}{/path/to/value}).",
                "properties": {
                    "args": {
                        "properties": {
                            "value": {
                                "description": "The template string with embedded ${'$'}{path} expressions.",
                                "type": "string"
                            }
                        },
                        "required": [
                            "value"
                        ],
                        "type": "object",
                        "unevaluatedProperties": false
                    },
                    "@call": {
                        "const": "formatString"
                    }
                },
                "required": [
                    "@call",
                    "args"
                ],
                "returnType": "string",
                "type": "object",
                "unevaluatedProperties": false
            },
            "setTheme": {
                "callableFrom": "agentOnly",
                "description": "Sets or updates the active theme on the target surface.",
                "properties": {
                    "args": {
                        "properties": {
                            "surfaceId": {
                                "description": "Optional target surface ID. Defaults to current surface.",
                                "type": "string"
                            },
                            "theme": {
                                "${'$'}ref": "anysdui_types.sample-designsystem.json#/${'$'}defs/ThemeSpec",
                                "description": "The ThemeSpec to apply."
                            }
                        },
                        "required": [
                            "theme"
                        ],
                        "type": "object",
                        "unevaluatedProperties": false
                    },
                    "@call": {
                        "const": "setTheme"
                    }
                },
                "required": [
                    "@call",
                    "args"
                ],
                "returnType": "void",
                "type": "object",
                "unevaluatedProperties": false
            },
            "setThemeMode": {
                "callableFrom": "agentOnly",
                "description": "Switches the theme mode of the target surface between light, dark, or system.",
                "properties": {
                    "args": {
                        "properties": {
                            "mode": {
                                "description": "Target theme mode: 'light', 'dark', or 'system'.",
                                "enum": [
                                    "light",
                                    "dark",
                                    "system"
                                ],
                                "type": "string"
                            },
                            "surfaceId": {
                                "description": "Optional target surface ID. Defaults to current surface.",
                                "type": "string"
                            }
                        },
                        "required": [
                            "mode"
                        ],
                        "type": "object",
                        "unevaluatedProperties": false
                    },
                    "@call": {
                        "const": "setThemeMode"
                    }
                },
                "required": [
                    "@call",
                    "args"
                ],
                "returnType": "void",
                "type": "object",
                "unevaluatedProperties": false
            }
        },
        "instructions": "Use DsRow and DsColumn for container layouts. Use DsText for typography and DsButton for user interactions. Bind dynamic data using RFC 6901 JSON pointers.",
        "title": "Sample Design System"
    }
    """
        .trimIndent()
