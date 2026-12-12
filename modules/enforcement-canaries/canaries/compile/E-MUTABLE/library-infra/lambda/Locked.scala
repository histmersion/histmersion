package com.histmersion.domain.library.canary

final class Locked:
  def each(locks: List[Object]): List[Int] = locks.map(lock => lock.synchronized(1))
