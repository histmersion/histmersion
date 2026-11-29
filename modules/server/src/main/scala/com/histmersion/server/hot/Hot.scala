package com.histmersion
package server.hot
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.problem.{Problem, ProblemLog, Problems}
import com.histmersion.util.problem.Text.sentence

import hearth.kindlings.optics.syntax.*
import ox.{supervised, Ox}

import scala.concurrent.duration.*
import com.histmersion.config.{ConfigReload, HotNode, HotPlan}
import com.histmersion.util.jobs.{Carried, Pinning}
import java.io.PrintWriter
import java.sql.Connection
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger, AtomicReference}
import java.util.concurrent.locks.ReentrantLock
import java.util.concurrent.{CompletableFuture, CountDownLatch, TimeUnit}
import java.util.logging.Logger
import javax.sql.DataSource
import scala.util.control.NonFatal
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.Server)
trait Hot[+A]:
  def name: Hot.Graph.Def.Name

  def use[B](f: A => B): B

  def peek: A

  def latest: A

object Hot:

  final class DataSource[A](pool: Hot[A])(of: A => javax.sql.DataSource) extends javax.sql.DataSource:
    private def now: javax.sql.DataSource = of(pool.peek)
    def getConnection(): Connection = pool.use(a => of(a).getConnection())
    def getConnection(username: String, password: String): Connection =
      pool.use(a => of(a).getConnection(username, password))

    def getLogWriter: PrintWriter = now.getLogWriter
    def setLogWriter(out: PrintWriter): Unit = now.setLogWriter(out)
    def setLoginTimeout(seconds: Int): Unit = now.setLoginTimeout(seconds)
    def getLoginTimeout: Int = now.getLoginTimeout
    def getParentLogger: Logger = now.getParentLogger
    def unwrap[T](iface: Class[T]): T =
      if iface.isInstance(this) then iface.cast(this) else now.unwrap(iface)
    def isWrapperFor(iface: Class[?]): Boolean = iface.isInstance(this) || now.isWrapperFor(iface)

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    override def toString = s"HotDataSource(${pool.name})"

  /** The hot component graph (docs/research-plugins.md §3.6): Ox has no `Hotswap`, so this is one.
    *
    *   - A NODE is built from the config and the current values of its dependencies, inside its OWN Ox scope, on a
    *     thread of its own: what the build acquires with `useInScope`/`releaseAfterScope` is released when that scope
    *     ends, which is when the node's value is retired (or at once, when the build fails).
    *   - A RELOAD computes the nodes the changed keys concern plus everything that depends on them ([[HotPlan.plan]]),
    *     builds them in that order into a new generation beside the running one, and publishes it — one
    *     `AtomicReference` swap — only when every one of them built. A failed build publishes nothing and closes what
    *     the reload had built.
    *   - A user PINS a generation ([[Hot.use]], [[pinned]], [[pin]]): its components are not closed while the pin is
    *     held. A retired component is closed once nobody pins it and its own `idle` check holds (a pool: no connection
    *     out); the reload waits for that up to a bound, then reports what is still in use, which goes on draining in
    *     the background — it is never closed under its user.
    *
    * The pin is a thread-local: the HTTP layer pins each request, and work handed to another thread carries its pin
    * over explicitly ([[carry]]). `C` is the config type (the server's is `HotConfig`).
    */
  final class Graph[C](initial: C, log: Graph.Log = Graph.Log.scribe) extends Pinning:
    import Graph.*

    private val defs = AtomicReference(Vector.empty[Def[C]])
    private val current = AtomicReference[Snap[C]](Snap(Generation(0L), initial, Map.empty))
    private val pinnedTL = ThreadLocal[Snap[C] | Null]()

    private val lock = ReentrantLock()

    private val draining = java.util.concurrent.ConcurrentHashMap[Instance, Unit]()
    private val closed = AtomicBoolean(false)

    def generation: Generation = seen.generation

    def config: C = seen.config

    private def seen: Snap[C] =
      val s = pinnedTL.get()
      if s == null then current.get() else s

    def nodes: List[Def.Name] = defs.get().map(_.name).toList

    def pin(): Pin =
      val s = pinnedTL.get()
      if s != null then
        s.acquire()
        Pin(s)
      else Pin(acquireCurrent())

    def within[A](p: Pin)(f: => A): A =
      val before = pinnedTL.get()
      pinnedTL.set(p.snap.asInstanceOf[Snap[C]])
      try f
      finally pinnedTL.set(before)

    def latest: C = current.get().config

    def latestGeneration: Generation = current.get().generation

    def pinned[A](f: => A): A =
      if pinnedTL.get() != null then f
      else
        val p = pin()
        try within(p)(f)
        finally p.release()

    def carry[A](f: => A): Carried[A] =
      val p = pin()
      Carried(() => within(p)(f), () => p.release())

    private def acquireCurrent(): Snap[C] =
      @annotation.tailrec
      def loop(): Snap[C] =
        val s = current.get()
        s.acquire()
        if current.get() eq s then s
        else
          s.release()
          loop()
      loop()

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def node[A](
        name: Def.Name,
        deps: List[Hot[?]] = Nil,
        keys: List[Def.Keys] = Nil,
        idle: A => Boolean = (_: A) => true,
        onPublish: A => Unit = (_: A) => ()
    )(build: BuildCtx[C, A] => Ox ?=> Either[Problem, A]): Either[Problem, Hot[A]] =
      locked {
        val d = Def[C](
          name,
          deps.map(h => HotNode.Deps(h.name.value)),
          keys,
          ctx => build(ctx.asInstanceOf[BuildCtx[C, A]]),
          v => idle(v.asInstanceOf[A]),
          v => onPublish(v.asInstanceOf[A])
        )
        for
          _ <- if closed.get() then Left(Closed) else Right(())
          _ <- HotPlan
            .order((defs.get() :+ d).map(_.spec).toList)
            .left
            .map(ps => Problem.Config.Unbuilt(Problem.Config.Scope(s"$name"), ps.toNonEmpty))
          s = current.get()
          i <- instantiate(d, BuildCtx[C, Any](s.config, None, None, Nil, n => s.nodes(n).value), s.generation)
        yield
          defs.updateAndGet(_ :+ d)
          val next = s.modify(_.nodes).using(_.updated(name, i))
          current.set(next)
          Handle[A](name)
      }

    final private class Handle[A](val name: Def.Name) extends Hot[A]:
      def use[B](f: A => B): B =
        val s = pinnedTL.get()
        if s != null && s.nodes.contains(name) then f(s.nodes(name).value.asInstanceOf[A])
        else
          val p = Pin(acquireCurrent())
          try within(p)(f(p.snap.nodes(name).value.asInstanceOf[A]))
          finally p.release()
      def peek: A =
        val s = pinnedTL.get()
        (if s != null && s.nodes.contains(name) then s else current.get()).nodes(name).value.asInstanceOf[A]
      def latest: A = current.get().nodes(name).value.asInstanceOf[A]
      @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
      override def toString = s"Hot($name)"

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def reload(
        next: C,
        changed: List[Def.Name],
        forced: Set[Def.Name] = Set.empty,
        drain: FiniteDuration = 10.seconds
    ): Either[Problems, Outcome] =
      locked {
        if closed.get() then Left(Closed)
        else
          val s = current.get()
          val specs = defs.get()
          HotPlan
            .plan(specs.map(_.spec).toList, changed.map(n => ConfigReload.Key(n.value)), forced)
            .flatMap { plan =>
              val byName = specs.map(d => d.name -> d).toMap
              val gen = Generation(s.generation.value + 1)
              val built = scala.collection.mutable.LinkedHashMap.empty[Def.Name, Instance]
              val failure = plan.iterator
                .map { name =>
                  val d = byName(name)
                  val ctx = BuildCtx[C, Any](
                    next,
                    s.nodes.get(name).map(_.value),
                    Some(s.config),
                    changed,
                    n =>
                      built
                        .get(n)
                        .orElse(s.nodes.get(n))
                        .map(_.value)
                        .getOrElse(throw IllegalStateException(s"hot graph: $name depends on $n, which has no value"))
                  )
                  instantiate(d, ctx, gen)
                    .map(i => built.update(name, i))
                    .left
                    .map(e => Problem.Config.Unbuilt(Problem.Config.Scope(s"$name"), NonEmptyVector.of(e)))
                }
                .collectFirst { case Left(e) => e }
              failure match
                case Some(e) =>
                  built.values.toList.reverse.foreach(_.close(log))
                  log.warn(Problem.Config.Unchanged(e))
                  Left(e)
                case None =>
                  val published = Snap(gen, next, s.nodes ++ built)
                  current.set(published)
                  val retired = plan.flatMap(s.nodes.get)
                  val onNew = Pin(published)
                  published.acquire()
                  val notes =
                    try
                      within(onNew)(plan.flatMap { name =>
                        try { byName(name).onPublish(built(name).value); None }
                        catch
                          case NonFatal(e) =>
                            Some(ProblemLog.unexpected(e, Problem.Where(s"the publish hook of $name, after the swap")))
                      })
                    finally onNew.release()
                  Right(Outcome(gen, plan, retire(retired.reverse, drain), notes))
            }
      }

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    private def retire(old: List[Instance], bound: FiniteDuration): List[Instance.Description] =
      if old.isEmpty then Nil
      else
        old.foreach(i => draining.put(i, ()))
        val own = Option(pinnedTL.get()).map(_.nodes.values.toSet).getOrElse(Set.empty[Instance])
        val done = CountDownLatch(1)
        val _ = Thread.ofVirtual().name("histmersion-hot-drain").start { () =>
          try
            old.foreach { i =>
              while !i.free do Thread.sleep(DrainPollMs)
              i.close(log)
              draining.remove(i)
            }
          catch case _: InterruptedException => ()
          finally done.countDown()
        }
        val deadline = System.nanoTime() + bound.toNanos
        def settled =
          old.forall(i => i.isClosed || i.freeBut(if own(i) then Instance.PinCount(1) else Instance.PinCount(0)))
        while !settled && System.nanoTime() < deadline do Thread.sleep(DrainPollMs)
        val busy =
          old.filterNot(i => i.isClosed || i.freeBut(if own(i) then Instance.PinCount(1) else Instance.PinCount(0)))
        if busy.isEmpty && !old.exists(own) then
          val _ = done.await(math.max(0L, deadline - System.nanoTime()), TimeUnit.NANOSECONDS)
        busy.foreach(i =>
          log.warn(
            Problem.Config
              .Drained(Problem.Raw.of(i.describe), Problem.Config.Drain.InUse(Problem.Count(bound.toSeconds)))
          )
        )
        busy.map(_.describe)

    def stillDraining: List[Instance.Description] =
      import scala.jdk.CollectionConverters.*
      draining.keySet.asScala.toList.map(_.describe).sorted

    def close(bound: FiniteDuration = 10.seconds): Unit =
      locked {
        if closed.compareAndSet(false, true) then
          val s = current.get()
          val order = HotPlan.order(defs.get().map(_.spec).toList).getOrElse(defs.get().map(_.name).toList)
          val deadline = System.nanoTime() + bound.toNanos
          (order.reverse.flatMap(s.nodes.get) ++ {
            import scala.jdk.CollectionConverters.*
            draining.keySet.asScala.toList
          }).distinct.foreach { i =>
            while !i.free && System.nanoTime() < deadline do Thread.sleep(DrainPollMs)
            if !i.free then
              log.warn(Problem.Config.Drained(Problem.Raw.of(i.describe), Problem.Config.Drain.ClosedInUse))
            i.close(log)
          }
      }

    private val Closed: Problem = Problem.Config.Unavailable(Problem.Config.Capability.HotGraph)

    private def locked[A](f: => A): A =
      lock.lock()
      try f
      finally lock.unlock()

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    private def instantiate(d: Def[C], ctx: BuildCtx[C, Any], gen: Generation): Either[Problem, Instance] =
      val built = CompletableFuture[Either[Problem, Any]]()
      val release = CountDownLatch(1)
      val ended = CountDownLatch(1)
      val _ = Thread.ofVirtual().name(s"histmersion-hot-${d.name}-$gen").start { () =>
        try
          supervised {
            val r =
              try d.build(ctx)
              catch case NonFatal(e) => Left(ProblemLog.unexpected(e, Problem.Where(s"building ${d.name}")))
            built.complete(r)
            if r.isRight then release.await()
          }
        catch
          case NonFatal(e) =>
            if !built.complete(Left(ProblemLog.unexpected(e, Problem.Where(s"the scope of ${d.name}")))) then
              log.warn(
                Problem.from(
                  e,
                  Problem.Where(s"closing the scope of ${d.name} (generation $gen)"),
                  Problem.Internal.Id.mint()
                )
              )
        finally ended.countDown()
      }
      built.get() match
        case Left(e) =>
          ended.await()
          Left(e)
        case Right(v) => Right(Instance(d.name, gen, v, () => d.idle(v), release, ended))

  object Graph:
    type Generation = Generation.T
    object Generation extends Newtype[Long, Pure]

    private[hot] val DrainPollMs = 20L

    trait Log:
      def info(m: Problem): Unit
      def warn(m: Problem): Unit
    object Log:

      val scribe: Log = new Log:
        @tolerated(LintRule.G47Root, "pending G47 (no FQN noise)")
        def info(m: Problem) = _root_.scribe.info(m.sentence)
        @tolerated(LintRule.G47Root, "pending G47 (no FQN noise)")
        def warn(m: Problem) = _root_.scribe.warn(m.sentence)

    final case class Outcome(
        generation: Generation,
        rebuilt: List[Def.Name],
        draining: List[Instance.Description],
        warnings: List[Problem]
    )

    final private[hot] case class Def[C](
        name: Def.Name,
        deps: List[HotNode.Deps],
        keys: List[Def.Keys],
        build: BuildCtx[C, Any] => Ox ?=> Either[Problem, Any],
        idle: Any => Boolean,
        onPublish: Any => Unit
    ):
      def spec: HotNode = HotNode(name, deps, keys)

    object Def:
      export HotNode.{Keys, Name}

    final private[hot] class Instance(
        val name: Def.Name,
        val generation: Generation,
        val value: Any,
        idle: () => Boolean,
        release: CountDownLatch,
        ended: CountDownLatch
    ):
      val users = AtomicInteger(0)
      private val closedFlag = AtomicBoolean(false)
      def isClosed: Boolean = closedFlag.get()
      private def idleNow: Boolean =
        try idle()
        catch case NonFatal(_) => true
      def free: Boolean = users.get() == 0 && idleNow

      @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
      def freeBut(own: Instance.PinCount): Boolean = users.get() <= own.value && idleNow
      @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
      def describe: Instance.Description =
        Instance.Description(s"$name (generation $generation, ${users.get()} pinned)")
      @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
      def close(log: Log): Unit =
        if closedFlag.compareAndSet(false, true) then
          release.countDown()
          if !ended.await(CloseWaitSeconds, TimeUnit.SECONDS) then
            log.warn(
              Problem.Config.Drained(
                Problem.Raw(s"$name (generation $generation)"),
                Problem.Config.Drain.Unclosed(Problem.Count(CloseWaitSeconds))
              )
            )

    object Instance:
      type Description = Description.T
      object Description extends Newtype[String, Pure]
      type PinCount = PinCount.T
      @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
      object PinCount extends Newtype[Int, Pure]

    private val CloseWaitSeconds = 60L

    final private[hot] case class Snap[C](generation: Generation, config: C, nodes: Map[Def.Name, Instance]):
      def acquire(): Unit = nodes.values.foreach(_.users.incrementAndGet())
      def release(): Unit = nodes.values.foreach(_.users.decrementAndGet())
