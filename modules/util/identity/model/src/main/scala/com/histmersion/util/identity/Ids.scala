package com.histmersion.util.identity

import com.histmersion.domain.kernel.entity.{Id, IdSource}
import java.time.Clock
import java.util.random.RandomGenerator

final class Ids(clock: Clock, random: RandomGenerator) extends IdSource:
  def next[E](): Id[E] = Id.v7[E](clock.instant(), Id.Random(high = random.nextLong(), low = random.nextLong()))
