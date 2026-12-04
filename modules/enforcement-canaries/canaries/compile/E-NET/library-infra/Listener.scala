package com.histmersion.domain.library.canary

import java.net.ServerSocket

final class Listener:
  def bound(): Boolean = new ServerSocket().isBound()
