package com.histmersion
package domain.automation.managers

import domain.automation.verified.managers.Capacity
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

trait Admission:
  def admitted(queues: Vector[Admission.Queue], room: Admission.Places): Map[Manager.Id, Admission.Places]

object Admission:
  type Places = Places.T
  object Places extends Newtype[Int, Pure]:
    def none: Places = Places(0)
    def counted(places: Places): BigInt = BigInt(unwrap(places))
    private[Admission] def of(count: BigInt): Places = carry(count.max(BigInt(0)).min(BigInt(Int.MaxValue)).toInt)

  final case class Queue(manager: Manager.Id, waiting: Places, quota: Places) derives CanEqual

  def roundRobin: Admission = RoundRobin()

  final private class RoundRobin extends Admission:
    def admitted(queues: Vector[Queue], room: Places): Map[Manager.Id, Places] =
      val demands = queues.foldRight(Capacity.none)((queue, rest) =>
        Capacity.preceded(
          rest,
          Capacity.demand(available = Places.counted(queue.waiting), quota = Places.counted(queue.quota))
        )
      )
      val capacity = Capacity.shared(demands = demands, room = Places.counted(room))
      queues.zipWithIndex
        .map((queue, index) => queue.manager -> Places.of(Capacity.shareAt(capacity, BigInt(index))))
        .toMap
