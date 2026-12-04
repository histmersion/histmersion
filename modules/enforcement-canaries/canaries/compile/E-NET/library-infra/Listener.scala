package com.histmersion.domain.library.canary

final class Listener:
  def bound(): Boolean = new java.net.ServerSocket().isBound()
