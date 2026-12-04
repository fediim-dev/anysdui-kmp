package dev.fediim.anysdui.protocol

object Fixtures {
    val hello =
        """
        {
          "version": "1.0",
          "createSurface": {
            "surfaceId": "surf_hello",
            "catalogId": "urn:anysdui:compose-material3:1.12.0-alpha03",
            "sendDataModel": false,
            "components": [
              {
                "id": "root",
                "component": "DsText",
                "text": "Hello World"
              }
            ]
          }
        }
        """
            .trimIndent()

    val profileCard =
        """
        {
          "version": "1.0",
          "createSurface": {
            "surfaceId": "surf_profile",
            "catalogId": "urn:anysdui:compose-material3:1.12.0-alpha03",
            "sendDataModel": false,
            "components": [
              {
                "id": "root",
                "component": "DsCard",
                "content": [
                  "column_1"
                ]
              },
              {
                "id": "column_1",
                "component": "DsColumn",
                "content": [
                  "text_name",
                  "text_email",
                  "row_1"
                ]
              },
              {
                "id": "text_name",
                "component": "DsText",
                "text": {
                  "@path": "/user/name"
                }
              },
              {
                "id": "text_email",
                "component": "DsText",
                "text": {
                  "@path": "/user/email"
                }
              },
              {
                "id": "row_1",
                "component": "DsRow",
                "content": [
                  "btn_increment"
                ]
              },
              {
                "id": "btn_increment",
                "component": "DsButton",
                "onClick": {
                  "event": {
                    "name": "increment"
                  }
                },
                "content": [
                  "btn_text"
                ]
              },
              {
                "id": "btn_text",
                "component": "DsText",
                "text": {
                  "@path": "/counter/value"
                }
              }
            ],
            "dataModel": {
              "user": {
                "name": "Ada",
                "email": "ada@example.com"
              },
              "counter": {
                "value": 0
              }
            }
          }
        }
        """
            .trimIndent()

    val counterUpdate =
        """
        {
          "version": "1.0",
          "updateDataModel": {
            "surfaceId": "surf_profile",
            "path": "/counter/value",
            "value": 1
          }
        }
        """
            .trimIndent()

    /** A2UI deletes a key by writing an explicit null at its path. */
    val dataModelDelete =
        """
        {
          "version": "1.0",
          "updateDataModel": {
            "surfaceId": "surf_profile",
            "path": "/user/email",
            "value": null
          }
        }
        """
            .trimIndent()

    /** An omitted path addresses the whole data model. */
    val dataModelRootReplace =
        """
        {
          "version": "1.0",
          "updateDataModel": {
            "surfaceId": "surf_profile",
            "value": { "counter": { "value": 7 } }
          }
        }
        """
            .trimIndent()

    val buttonAction =
        """
        {
          "version": "1.0",
          "action": {
            "name": "increment",
            "surfaceId": "surf_profile",
            "sourceComponentId": "btn_increment",
            "timestamp": "2026-07-13T15:20:00Z",
            "context": {}
          }
        }
        """
            .trimIndent()

    /** A fire-and-forget action, answered by an ordinary data-model write. */
    val formActionResponse =
        """
        [
          {
            "version": "1.0",
            "action": {
              "name": "submitForm",
              "surfaceId": "surf_profile",
              "sourceComponentId": "btn_submit",
              "timestamp": "2026-07-13T15:20:00Z",
              "context": {
                "input_field": "Ada"
              }
            }
          },
          {
            "version": "1.0",
            "updateDataModel": {
              "surfaceId": "surf_profile",
              "path": "/form/status",
              "value": "Submitted"
            }
          }
        ]
        """
            .trimIndent()

    /** Renderer -> agent error attributed to a surface. */
    val surfaceError =
        """
        {
          "version": "1.0",
          "error": {
            "code": "MALFORMED_FRAME",
            "message": "Could not parse message",
            "surfaceId": "surf_profile"
          }
        }
        """
            .trimIndent()

    /** VALIDATION_FAILED additionally requires the failing path. */
    val validationError =
        """
        {
          "version": "1.0",
          "error": {
            "code": "VALIDATION_FAILED",
            "message": "Expected stringOrPath, got integer",
            "surfaceId": "surf_profile",
            "path": "/components/0/text"
          }
        }
        """
            .trimIndent()

    /**
     * Agent → renderer call of a renderer-side function; the v1.0 schema requires
     * `callFunction.catalogId` here.
     */
    val callRendererFunction =
        """
        {
          "version": "1.0",
          "callRendererFunction": {
            "functionCallId": "fc_1",
            "callFunction": {
              "@call": "setThemeMode",
              "catalogId": "urn:anysdui:compose-material3:1.12.0-alpha03",
              "args": { "mode": "dark" }
            }
          }
        }
        """
            .trimIndent()

    /** Renderer → agent answer to [callRendererFunction]. */
    val rendererFunctionResponse =
        """
        {
          "version": "1.0",
          "rendererFunctionResponse": {
            "functionCallId": "fc_1",
            "value": { "status": "ok" }
          }
        }
        """
            .trimIndent()

    /**
     * Renderer → agent call of an agent-side function; `catalogId` is optional in this direction.
     */
    val callAgentFunction =
        """
        {
          "version": "1.0",
          "callAgentFunction": {
            "surfaceId": "surf_profile",
            "functionCallId": "afc_1",
            "callFunction": {
              "@call": "queryInventory",
              "args": { "sku": "ITEM-404" }
            }
          }
        }
        """
            .trimIndent()

    /** Agent → renderer failure answer to [callAgentFunction]. */
    val agentFunctionResponseError =
        """
        {
          "version": "1.0",
          "agentFunctionResponse": {
            "functionCallId": "afc_1",
            "error": { "code": "INVALID_FUNCTION_CALL", "message": "Function not found: queryInventory" }
          }
        }
        """
            .trimIndent()
}
