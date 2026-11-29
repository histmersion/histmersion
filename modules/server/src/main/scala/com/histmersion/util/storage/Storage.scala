package com.histmersion
package util.storage

import java.nio.file.{Files, Path}
import java.util.concurrent.ConcurrentHashMap
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{atBoundary, BoundaryKind}
import com.histmersion.lint.{tolerated, LintRule}

trait Storage:
  def find(location: Location): Option[Store]

  @tolerated(LintRule.SilentInterp, "pending G35 (a vocabulary renders through its wire string)")
  def store(location: Location): Store =
    find(location).getOrElse(throw IllegalStateException(s"no directory is configured for $location"))

  def scratch(purpose: Storage.ScratchPurpose): Scratch

@atBoundary(BoundaryKind.Process, "gives each storage location its file store")
object Storage:

  type ScratchPurpose = ScratchPurpose.T
  @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
  object ScratchPurpose extends Newtype[String, Pure]

  def apply(roots: Location => Option[Path], temp: () => Path): Storage = Implementation(roots, temp)

  def at(location: Location, root: Path): Store = DiskStore(location, root)

  final private class Implementation(roots: Location => Option[Path], temp: () => Path) extends Storage:
    def find(location: Location): Option[Store] = roots(location).map(DiskStore(location, _))

    @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
    def scratch(purpose: ScratchPurpose): Scratch =
      val base = temp()
      Files.createDirectories(base)
      val dir = Files.createTempDirectory(base, purpose.value)
      val s = DiskStore(Location.Scratch, dir)
      new Scratch:
        def store: Store = s
        def close(): Unit =
          val _ = s.deleteTree(Store.Key.Root)

  final class InMemory extends Storage:
    private val stores = ConcurrentHashMap[Location, MemoryStore]()

    @tolerated(LintRule.SilentInterp, "pending G35 (a vocabulary renders through its wire string)")
    def find(location: Location): Option[Store] =
      Some(stores.computeIfAbsent(location, l => MemoryStore(l, s"memory:$l")))

    @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
    def scratch(purpose: ScratchPurpose): Scratch =
      val s = MemoryStore(Location.Scratch, s"memory:scratch:$purpose")
      new Scratch:
        def store: Store = s
        def close(): Unit =
          val _ = s.deleteTree(Store.Key.Root)
