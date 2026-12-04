package com.histmersion.domain.library.canary

import java.time.Instant

final class Moments:
  def epoch: Moment = Moment(Instant.EPOCH)
