package com.histmersion
package util.mcp
import hearth.kindlings.jsoniterderivation.JsoniterConfig
import com.histmersion.util.json.JsonCodec

object ToolInputs:
  given unknown: JsonCodec.Unknown = JsonCodec.Unknown.Refused

  given schemas: JsoniterConfig = JsonCodec.schemas
