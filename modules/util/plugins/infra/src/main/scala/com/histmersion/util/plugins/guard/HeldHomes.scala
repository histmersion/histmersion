package com.histmersion
package util.plugins.guard

import util.storage.{Files, Key, Location, Root}

import java.util.concurrent.locks.ReentrantReadWriteLock

final class HeldHomes private (homes: Vector[HeldHomes.Home]):
  def during[A](places: Vector[Root])(work: => A): A =
    HeldHomes.holding(homes.filter(home => places.exists(home.holds)).toList, work)

object HeldHomes:
  def none: HeldHomes = HeldHomes(Vector.empty)

  def of(homes: Vector[Home]): HeldHomes = HeldHomes(homes)

  final class Home(val location: Location, val root: Root):
    private val lock = ReentrantReadWriteLock()

    def holds(place: Root): Boolean =
      inside(home = root, place = place) ||
        Files.existing(location, root).toOption.exists(files => inside(home = files.path(Key.Root), place = place))

    def shared[A](work: => A): A =
      lock.readLock().lock()
      try work
      finally lock.readLock().unlock()

    def exclusively[A](work: => A): Option[A] =
      if lock.writeLock().tryLock() then
        try Some(work)
        finally lock.writeLock().unlock()
      else None

  private def inside(home: Root, place: Root): Boolean = home.placing(place) == Root.Placement.Inside

  private def holding[A](held: List[Home], work: => A): A = held match
    case Nil          => work
    case home :: rest => home.shared(holding(rest, work))
