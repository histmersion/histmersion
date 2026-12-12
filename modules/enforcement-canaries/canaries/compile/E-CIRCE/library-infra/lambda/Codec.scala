package com.histmersion.domain.library.canary

import io.circe.*

final class Codec:
  def json(asked: Option[Int]): Option[Any] = asked.map(_ => new Json)
