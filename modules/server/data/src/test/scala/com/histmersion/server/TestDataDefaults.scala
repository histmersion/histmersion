package com.histmersion
package server

import config.data.{BundlesConfig, HistoryConfig, MergeConfig}
import domain.automation.agents.RunSupervisor
import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.checks.Check
import domain.library.sources.{Source, SourceService}
import util.data.backup.{Backup, BackupJobs, BackupService, Restore, StoredArchives}
import util.data.exchange.{
  BundleEncoding,
  BundleService,
  Carried,
  History,
  ImportedBundles,
  ImportHistory,
  ManifestEncoding,
  MergeApply,
  MergeHistory,
  MergePlanner,
  MergePlans,
  MergeRule,
  PlanRelabels,
  Report,
  Session,
  StoredBundles,
  StoredImports
}
import util.data.maintenance.{Maintenance, MaintenanceService, Permit}
import util.database.{Schema, SharedMemory, Writes}
import util.identity.{Alias, IdentityExchange, Ids, Origin, OriginService, Record}
import util.jobs.{Job, JobService, MergeApplyRuns}
import util.nonempty.NonEmptyVector
import util.runtime.{Live, Response as StreamResponse}
import util.storage.{Content, Files, Location, Root}

import org.ekrich.config.Config

import java.time.Duration
import java.util.Random

object TestDataDefaults extends TestResearchDefaults:
  def merges(config: Config, backups: BackupWiring^): MergeWiring =
    val settings = HistoryConfig.read(config).fold(error => throw AssertionError(error.toString), identity)
    val memory = SharedMemory()
    val labels = new History.Labels:
      def target(reference: History.Reference): Either[Problems, Option[Id[Record]]] =
        val _ = reference
        Right(None)
      def names(
          records: Set[History.Key]
      ): Either[Problems, Map[History.Key, PlanRelabels.Label]] =
        val _ = records
        Right(Map.empty)
      def redirects(record: Id[Record]): Either[Problems, Vector[Alias]] =
        val _ = record
        Right(Vector.empty)
      def counts(
          merges: Set[Id[History.Merge]]
      ): Either[Problems, Map[Id[History.Merge], Report.Count]] =
        val _ = merges
        Right(Map.empty)
    MergeWiring(
      Session.Service.InMemory(memory.cell(Map.empty), clock, backups.permit),
      History.InMemory(memory.cell(History.State.empty), labels),
      Live.fixed(settings),
      MergeApplyRuns.InMemory(
        JobService.InMemory(memory.cell(Map.empty[Id[Job], Job]), clock, Ids(clock, Random(87))),
        memory.cell(())
      ),
      Live.fixed(MergeConfig.waitForRequest(config).fold(error => throw AssertionError(error.toString), identity))
    )

  def bundles(config: Config, backups: BackupWiring^): BundleWiring^ =
    val settings = BundlesConfig.read(config).fold(error => throw AssertionError(error.toString), identity)
    val archives = StoredBundles(
      Files.inMemory(Location.Bundles),
      BundleWiring.unbound(DataComposition.dataRegistry),
      settings,
      Schema.Version("116"),
      BundleEncoding.withManifests(ManifestEncoding()),
      clock
    )
    val origins = OriginService.InMemory(Some(Origin(origin, None, Record.Time.lift.carried(Source.Time.of(clock)))))
    val memory = SharedMemory()
    val previous = memory.cell(MergeHistory.State.empty)
    val foundation = MergeRule.Set.Foundation(
      origins,
      IdentityExchange.InMemory(memory.cell(IdentityExchange.State.empty)),
      MergeHistory.InMemory(previous),
      memory
    )
    val snapshots = MergeRule.Set
      .of(DataComposition.dataRegistry, Vector.empty, foundation)
      .fold(problems => throw AssertionError(problems.toString), identity)
    val plans = MergePlans.InMemory(MergePlanner.InMemory(memory.cell(()), snapshots), snapshots, archives)
    val mergeSettings = MergeConfig.read(config).fold(error => throw AssertionError(error.toString), identity)
    BundleWiring(
      BundleService.InMemory(archives, backups.permit),
      origins,
      Live.fixed(settings),
      backups.permit,
      BundleWiring.Planning(plans, Live.fixed(mergeSettings)),
      ImportedBundles.InMemory(
        memory.cell(()),
        snapshots,
        archives,
        StoredImports(Vector.empty, Files.inMemory(Location.Scratch), settings.chunk, DataComposition.dataRegistry),
        Vector.empty,
        ImportHistory
          .InMemory(memory.cell(History.State.empty), previous, Carried.Site(clock, Ids(clock, Random(83)), origin)),
        backups.permit
      ),
      new BundleWiring.Applying:
        def service(backup: MergeApply.Backups): MergeApply^ =
          MergeApply.InMemory(
            memory.cell(()),
            snapshots,
            archives,
            StoredImports(Vector.empty, Files.inMemory(Location.Scratch), settings.chunk, DataComposition.dataRegistry),
            Vector.empty,
            backup,
            MergeApply.Journal.InMemory(
              memory.cell(History.State.empty),
              previous,
              memory.cell(Map.empty),
              Carried.Site(clock, Ids(clock, Random(89)), origin)
            ),
            new MergeApply.FollowUps:
              def record(plan: MergePlanner.Result, merge: Id[History.Merge], backup: Backup.File, creator: Creator)(
                  using
                  WriteTx,
                  Granted.SettingsWrite
              ): Either[Problems, MergeApply.Followed] =
                val _ = (plan, merge, backup, creator)
                Right(MergeApply.Followed(Vector.empty, Report.LogEntry(1)))
            ,
            backups.permit
          )
    )

  def backups: BackupWiring^ =
    val archives = StoredArchives(
      Files.inMemory(Location.Backups),
      new StoredArchives.Dump:
        def write(reservation: Files.Reservation^): Either[Problems, Unit] =
          reservation.write(Content.utf8("PGDMP test archive"))
      ,
      clock,
      Files.Count(1024L)
    )
    val permit = Permit()
    val service = BackupService.InMemory(archives, permit)
    BackupWiring(
      service,
      BackupJobs(service, clock),
      Live.fixed(
        Backup.Settings(
          directory = Root("temporary-backups"),
          tools = Root("tools"),
          timeout = Duration.ofSeconds(30),
          waitForRequest = Duration.ZERO,
          keep = Backup.Keep(2),
          drain = Duration.ofSeconds(1),
          restore = Restore.Settings(timeout = Duration.ofSeconds(30), jobs = Restore.Jobs(1))
        )
      ),
      Live.fixed(StreamResponse.ChunkSize(1024)),
      Live.fixed(Files.Count(1024L)),
      permit,
      new MergeApply.Backups:
        def create(creator: Creator)(using granted: Granted.SettingsWrite): Either[Problems, Backup.File] =
          val _ = (creator, granted)
          archives.create(Backup.Time.now(clock), Backup.Keep(2)).map(_.file)
    )
  def maintenance(sources: SourceService, backups: BackupWiring^): MaintenanceWiring^ =
    val registered = DataComposition.dataRegistry.tables.map(_._2.name).toSet
    val budget = Check.Budget(100000)
    val site = new Maintenance.Site:
      def prepare(file: Backup.File): Either[Problems, Restore.Prepared^] =
        Left(NonEmptyVector.one(Backup.Refused.Missing(file)))
      def guarded(): Either[Problems, Maintenance.Rows] = sources.citekeys.map(Maintenance.Rows.counted(_))
      def exclusive[A](prepared: Restore.Prepared^, patience: Duration, creator: Creator)(
          work: (Maintenance.Quiet^, Restore.Prepared^) -> Either[Problems, A]
      )(using Granted.SettingsWrite): Either[Problems, A] = Left(NonEmptyVector.one(Maintenance.Refused.Stopped))
      def tables(): Either[Problems, Set[Schema.Table]] = Right(registered)
      def vacuum(table: Schema.Table, analyze: Schema.Analyze): Either[Problems, Maintenance.Vacuumed] =
        val _ = analyze
        val stats = Schema.Statistics(Schema.DeadRows(0L), Schema.Bytes(0L))
        Right(Maintenance.Vacuumed(table, stats, stats, Backup.Elapsed(0L)))
      def reindex(slice: Maintenance.Slice, creator: Creator)(using
          Granted.SettingsWrite
      ): Either[Problems, Maintenance.Reindexed] =
        sources.reindexed(slice, budget, creator)
    MaintenanceWiring(
      Live.fixed(Maintenance.Settings(Vector(Schema.Table("sources")))),
      Live.fixed(budget),
      Writes.open,
      new MaintenanceWiring.Factory:
        def apply(
            owners: Maintenance.Owners,
            recovery: Maintenance.Recovery,
            supervisor: Option[RunSupervisor]
        ): MaintenanceService =
          val _ = owners
          val _ = recovery
          val _ = supervisor
          MaintenanceService.InMemory(site, backups.permit, registered)
    )
