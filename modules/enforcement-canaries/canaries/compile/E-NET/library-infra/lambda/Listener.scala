package com.histmersion.domain.library.canary

import java.net.*

final class Listener:
  def bound(asked: Option[Int]): Option[Boolean] = asked.map(_ => new ServerSocket().isBound())
