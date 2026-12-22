package com.histmersion
package domain.automation.verified.scheduler

import stainless.lang.StaticChecks.*

final case class Admission(
    started: BigInt,
    room: BigInt,
    pool: BigInt,
    poolCap: BigInt,
    overcommitPercent: BigInt,
    manager: BigInt,
    managerCap: BigInt
)

object Admission:
  private def atLeast(floor: BigInt, value: BigInt): BigInt = if value >= floor then value else floor

  def poolLimit(admission: Admission): BigInt = {
    atLeast(floor = BigInt(0), value = admission.poolCap) * atLeast(
      floor = BigInt(100),
      value = admission.overcommitPercent
    ) /
      BigInt(100)
  }.ensuring(result => result >= 0 && result >= atLeast(floor = BigInt(0), value = admission.poolCap))

  def admits(admission: Admission, blocked: Boolean, draining: Boolean): Boolean = {
    !draining && !blocked && admission.started < admission.room && admission.pool < poolLimit(admission) &&
    admission.manager < admission.managerCap
  }.ensuring(result =>
    !result || (!draining && !blocked && admission.started + 1 <= admission.room &&
      admission.pool + 1 <= poolLimit(admission) && admission.manager + 1 <= admission.managerCap)
  )

  def drainAdmitsNothing(admission: Admission, blocked: Boolean): Boolean = {
    !admits(admission = admission, blocked = blocked, draining = true)
  }.ensuring(result => result)

  def blockedNeverStarts(admission: Admission, draining: Boolean): Boolean = {
    !admits(admission = admission, blocked = true, draining = draining)
  }.ensuring(result => result)

  def fullRoomAdmitsNothing(admission: Admission, blocked: Boolean, draining: Boolean): Boolean = {
    admission.started < admission.room || !admits(admission = admission, blocked = blocked, draining = draining)
  }.ensuring(result => result)
