package com.histmersion.domain.library.canary

import com.histmersion.canary.capability.Http
import com.histmersion.kernel.Secret

final class SecretLeaks:
  def leak(secret: Secret[String], http: Http): Secret[String] = secret.map(value => http.get(value))
