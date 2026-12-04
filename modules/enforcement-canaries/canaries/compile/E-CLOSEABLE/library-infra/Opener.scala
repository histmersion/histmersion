package com.histmersion.domain.library.canary

final class Opener:
  def open(): AutoCloseable = () => ()
