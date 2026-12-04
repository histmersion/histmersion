package com.histmersion.api.library.canary

import sttp.tapir.{Schema, SchemaType}

final class TitleSchema:
  def schema: Schema[Int] = Schema(SchemaType.SInteger())
