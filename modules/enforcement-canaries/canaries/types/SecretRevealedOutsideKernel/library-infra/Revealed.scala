package com.histmersion.domain.library.canary

import com.histmersion.kernel.Secret

final class Revealed:
  def text(secret: Secret[String]): String = secret.reveal(using Secret.Use())
