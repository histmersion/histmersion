package com.histmersion.domain.library.canary

import stainless.lang.StaticChecks.Ensuring

final class Successor:
  def same: Successor = this.ensuring(_ => true)
