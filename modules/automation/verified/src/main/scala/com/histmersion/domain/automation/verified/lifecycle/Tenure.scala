package com.histmersion
package domain.automation.verified.lifecycle

import stainless.lang.StaticChecks.*

final case class Tenure(holder: BigInt, fence: BigInt, until: BigInt)

object Tenure:
  def vacant: Tenure = {
    Tenure(holder = BigInt(0), fence = BigInt(0), until = BigInt(0))
  }.ensuring(result => result.holder == 0 && result.fence == 0)

  def acts(tenure: Tenure, holder: BigInt, fence: BigInt, now: BigInt): Boolean = {
    holder > 0 && tenure.holder == holder && tenure.fence == fence && now < tenure.until
  }.ensuring(result => !result || tenure.holder == holder && tenure.fence == fence && now < tenure.until)

  def renews(tenure: Tenure, holder: BigInt, now: BigInt, ttl: BigInt): Boolean = {
    holder > 0 && ttl > 0 && tenure.holder == holder && now < tenure.until
  }.ensuring(result => !result || ttl > 0 && tenure.holder == holder)

  def takes(tenure: Tenure, holder: BigInt, now: BigInt, ttl: BigInt): Boolean = {
    holder > 0 && ttl > 0 && tenure.until <= now
  }.ensuring(result => !result || ttl > 0 && tenure.until <= now)

  def claim(tenure: Tenure, holder: BigInt, now: BigInt, ttl: BigInt): Tenure = {
    if renews(tenure = tenure, holder = holder, now = now, ttl = ttl) then
      Tenure(holder = holder, fence = tenure.fence, until = now + ttl)
    else if takes(tenure = tenure, holder = holder, now = now, ttl = ttl) then
      Tenure(holder = holder, fence = tenure.fence + 1, until = now + ttl)
    else tenure
  }.ensuring(result =>
    result.fence >= tenure.fence &&
      (result.holder == tenure.holder || result.fence == tenure.fence + 1) &&
      (!(renews(tenure = tenure, holder = holder, now = now, ttl = ttl) ||
        takes(tenure = tenure, holder = holder, now = now, ttl = ttl)) ||
        acts(tenure = result, holder = holder, fence = result.fence, now = now))
  )

  def release(tenure: Tenure, holder: BigInt, fence: BigInt, now: BigInt): Tenure = {
    if tenure.holder == holder && tenure.fence == fence && now < tenure.until then
      Tenure(holder = tenure.holder, fence = tenure.fence, until = now)
    else tenure
  }.ensuring(result =>
    result.fence == tenure.fence && result.holder == tenure.holder &&
      !acts(tenure = result, holder = holder, fence = fence, now = now)
  )

  def oneActs(
      tenure: Tenure,
      one: BigInt,
      oneFence: BigInt,
      other: BigInt,
      otherFence: BigInt,
      now: BigInt
  ): Boolean = {
    !(acts(tenure = tenure, holder = one, fence = oneFence, now = now) &&
      acts(tenure = tenure, holder = other, fence = otherFence, now = now)) ||
    one == other && oneFence == otherFence
  }.ensuring(result => result)

  def takeoverFences(tenure: Tenure, holder: BigInt, now: BigInt, ttl: BigInt, later: BigInt): Boolean = {
    !takes(tenure = tenure, holder = holder, now = now, ttl = ttl) ||
    !acts(
      tenure = claim(tenure = tenure, holder = holder, now = now, ttl = ttl),
      holder = tenure.holder,
      fence = tenure.fence,
      now = later
    )
  }.ensuring(result => result)

  def expiryFences(tenure: Tenure, holder: BigInt, fence: BigInt, now: BigInt): Boolean = {
    now < tenure.until || !acts(tenure = tenure, holder = holder, fence = fence, now = now)
  }.ensuring(result => result)
