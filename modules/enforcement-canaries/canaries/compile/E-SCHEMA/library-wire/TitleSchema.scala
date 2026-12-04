package com.histmersion.api.library.canary

import sttp.tapir.Schema

final class TitleSchema:
  def schema: Schema[Int] = Schema("title")
