package com.histmersion.api.library.canary

import sttp.tapir.{Schema, SchemaType}

final class TitleSchema:
  def schemas(asked: Option[Int]): Option[Schema[Int]] = asked.map(_ => Schema(SchemaType.SInteger()))
