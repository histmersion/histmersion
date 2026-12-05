package com.histmersion.kernel.verified.paging

import stainless.lang.StaticChecks.*

object Pages:
  def count(total: BigInt, size: BigInt): BigInt = {
    if total >= 0 && size >= 1 then (total + size - 1) / size else BigInt(0)
  }.ensuring(result =>
    result >= 0 && (
      !(total >= 0 && size >= 1) || (
        result * size >= total && (result == 0 || (result - 1) * size < total) && (result == 0) == (total == 0)
      )
    )
  )

  def last(total: BigInt, size: BigInt): BigInt = {
    if total >= 1 && size >= 1 then (total - 1) / size * size else BigInt(0)
  }.ensuring(result =>
    result >= 0 && (
      !(total >= 1 && size >= 1) || (result % size == 0 && result < total && total <= result + size)
    ) && (total >= 1 && size >= 1 || result == 0)
  )

  def follows(from: BigInt, size: BigInt, total: BigInt): Boolean = {
    from >= 0 && size >= 1 && total >= 0 && from + size < total
  }.ensuring(result => !result || (from + size > from && from + size < total))
