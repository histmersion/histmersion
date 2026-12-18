package com.histmersion
package util.data.registry

import util.data.backup.Backup
import util.data.checks.Rule
import util.data.diagnostics.Figure
import util.data.exchange.{Entry, Kind, MergeRule}
import util.data.maintenance.{CacheSpec, Task}
import util.data.mirror.Export
import util.database.Schema
import util.storage.Location

import scala.annotation.tailrec

final case class Registry private (contributions: Vector[Contribution]) derives CanEqual:
  def owners: Vector[Contribution.Owner] = contributions.map(_.owner)

  def tables: Vector[(Contribution.Owner, OwnedTable)] =
    contributions.flatMap(contribution => contribution.tables.map(table => contribution.owner -> table))

  def ownerOf(table: Schema.Table): Option[Contribution.Owner] =
    tables.collectFirst { case (owner, owned) if owned.name == table => owner }

  def stores: Vector[(Contribution.Owner, Contribution.Store)] =
    contributions.flatMap(contribution => contribution.stores.map(store => contribution.owner -> store))

  def at(location: Location): Option[Contribution.Store] = stores.find(_._2.location == location).map(_._2)

  def backups: Vector[(Contribution.Owner, Backup.Share)] = contributions.map(value => value.owner -> value.backup)

  def carried: Vector[(Contribution.Owner, Entry)] =
    contributions.flatMap(value => value.carried.map(entry => value.owner -> entry))

  def mergeRules: Vector[(Contribution.Owner, MergeRule)] =
    contributions.flatMap(value => value.mergeRules.map(rule => value.owner -> rule))

  def mirror: Vector[(Contribution.Owner, Export)] =
    contributions.flatMap(value => value.mirror.map(document => value.owner -> document))

  def caches: Vector[(Contribution.Owner, CacheSpec)] =
    contributions.flatMap { value =>
      (value.caches ++ value.stores.flatMap(store => store.caches.map(CacheSpec.stored(store.location, _))))
        .map(cache => value.owner -> cache)
    }

  def tasks: Vector[(Contribution.Owner, Task)] =
    contributions.flatMap(value => value.tasks.map(task => value.owner -> task))

  def task(name: Task.Name): Option[(Contribution.Owner, Task)] = tasks.find(_._2.name == name)

  def checks: Vector[(Contribution.Owner, Rule)] =
    contributions.flatMap(value => value.checks.map(rule => value.owner -> rule))

  def reports(names: Vector[Rule.Name]): Either[Registry.Conflict, Vector[(Contribution.Owner, Rule)]] =
    val available = checks.sortBy(_._2.report)
    if names.isEmpty then Right(available)
    else
      names.distinct.foldLeft[Either[Registry.Conflict, Vector[(Contribution.Owner, Rule)]]](Right(Vector.empty)) {
        (found, name) =>
          found.flatMap(selected =>
            available.find(_._2.name == name).toRight(Registry.Conflict.UnknownCheck(name)).map(selected :+ _)
          )
      }

  def fixes(names: Vector[Rule.Name]): Vector[(Contribution.Owner, Rule)] =
    checks
      .filter { (_, rule) =>
        rule.fix.exists(fix => fix.selection == Rule.Selection.EveryFix || names.contains(rule.name))
      }
      .sortBy(_._2.fix.map(_.rank))

  def figures: Vector[(Contribution.Owner, Figure.Noun)] =
    contributions.flatMap(value => value.figures.map(noun => value.owner -> noun))

  def aliases: Vector[(Contribution.Owner, AliasFamily)] =
    contributions.flatMap(value => value.aliases.map(alias => value.owner -> alias)).sortBy(_._2.order)

  def aliasOf(kind: Kind): Option[AliasFamily] = aliases.map(_._2).find(_.labels.contains(kind))

  def importSteps: Vector[Registry.Import] =
    carried
      .flatMap { (owner, entry) =>
        entry.steps.map(step => Registry.Import(owner = owner, entry = entry.name, step = step))
      }
      .sortWith { (left, right) =>
        val stages = Integer.compare(left.step.stage.ordinal, right.step.stage.ordinal)
        val ranks = summon[Ordering[Entry.Rank]].compare(left.step.rank, right.step.rank)
        if stages != 0 then stages < 0
        else if ranks != 0 then ranks < 0
        else Entry.Name.codepoint.lt(left.entry, right.entry)
      }

object Registry:
  final case class Import(owner: Contribution.Owner, entry: Entry.Name, step: Entry.Step) derives CanEqual

  enum Conflict derives CanEqual:
    case DuplicateOwner(owner: Contribution.Owner)
    case DuplicateStore(location: Location)
    case DuplicateCache(name: Contribution.Cache.Name)
    case DuplicateTable(table: Schema.Table)
    case DuplicateEntry(name: Entry.Name)
    case DuplicateRecord(kind: Kind)
    case DuplicateMergeRule(kind: Kind)
    case DuplicateMirror(name: Export.Name)
    case DuplicateCheck(name: Rule.Name)
    case DuplicateTask(name: Task.Name)
    case DuplicateFigure(noun: Figure.Noun)
    case ForeignTable(owner: Contribution.Owner, table: Schema.Table)
    case MissingRecordTable(entry: Entry.Name)
    case MismatchedRecordEntry(kind: Kind, entry: Entry.Name)
    case MissingImportSteps(entry: Entry.Name)
    case DuplicateImportStep(entry: Entry.Name, step: Entry.Step)
    case UnknownCheck(name: Rule.Name)
    case DuplicateAliasFamily(noun: AliasFamily.Noun)
    case DuplicateFamilyLabel(kind: Kind)

  def from(contributions: Vector[Contribution]): Either[Conflict, Registry] =
    val stores = contributions.flatMap(_.stores)
    val candidate = new Registry(contributions)
    for
      _ <- duplicate(contributions.map(_.owner)).map(Conflict.DuplicateOwner(_)).toLeft(())
      _ <- duplicate(stores.map(_.location)).map(Conflict.DuplicateStore(_)).toLeft(())
      _ <- duplicate(candidate.caches.map(_._2.name)).map(Conflict.DuplicateCache(_)).toLeft(())
      _ <- duplicate(candidate.tables.map(_._2.name)).map(Conflict.DuplicateTable(_)).toLeft(())
      _ <- duplicate(candidate.carried.map(_._2.name)).map(Conflict.DuplicateEntry(_)).toLeft(())
      _ <- duplicate(candidate.carried.flatMap(_._2.record)).map(Conflict.DuplicateRecord(_)).toLeft(())
      _ <- duplicate(candidate.mergeRules.map(_._2.kind)).map(Conflict.DuplicateMergeRule(_)).toLeft(())
      _ <- duplicate(candidate.mirror.map(_._2.name)).map(Conflict.DuplicateMirror(_)).toLeft(())
      _ <- duplicate(candidate.checks.map(_._2.name)).map(Conflict.DuplicateCheck(_)).toLeft(())
      _ <- duplicate(candidate.tasks.map(_._2.name)).map(Conflict.DuplicateTask(_)).toLeft(())
      _ <- duplicate(candidate.figures.map(_._2)).map(Conflict.DuplicateFigure(_)).toLeft(())
      _ <- duplicate(candidate.aliases.map(_._2.noun)).map(Conflict.DuplicateAliasFamily(_)).toLeft(())
      _ <- duplicate(candidate.aliases.flatMap(_._2.labels)).map(Conflict.DuplicateFamilyLabel(_)).toLeft(())
      _ <- contributions.iterator.flatMap(invalid).nextOption().toLeft(())
    yield candidate

  private def invalid(contribution: Contribution): Vector[Conflict] =
    val owned = contribution.tables.map(_.name).toSet
    val cached = contribution.caches.flatMap(_.holding match
      case CacheSpec.Holding.InTables(tables)                           => tables
      case CacheSpec.Holding.InMemory | CacheSpec.Holding.InStore(_, _) => Vector.empty)
    val claimed = contribution.backup.guarded.map(_.table) ++ contribution.backup.rowsLeftOut ++
      contribution.carried.flatMap(_.table) ++ contribution.mergeRules.flatMap(_.label.map(_.table)) ++ cached ++
      contribution.aliases.flatMap(alias => Vector(alias.record.table, alias.alias.table))
    val foreign =
      claimed.filterNot(owned).map(table => Conflict.ForeignTable(owner = contribution.owner, table = table))
    foreign ++ contribution.carried.flatMap { entry =>
      val table = Option.when(entry.record.nonEmpty && entry.table.isEmpty)(Conflict.MissingRecordTable(entry.name))
      val name =
        entry.record.filter(_.entry != entry.name).map(kind => Conflict.MismatchedRecordEntry(kind, entry.name))
      val steps = Option.when(entry.steps.isEmpty)(Conflict.MissingImportSteps(entry.name))
      val repeated = duplicate(entry.steps).map(step => Conflict.DuplicateImportStep(entry = entry.name, step = step))
      Vector(table, name, steps, repeated).flatten
    }

  private def duplicate[A](values: Vector[A]): Option[A] =
    @tailrec def loop(rest: List[A], seen: Set[A]): Option[A] = rest match
      case head :: _ if seen(head) => Some(head)
      case head :: tail            => loop(tail, seen + head)
      case Nil                     => None
    loop(values.toList, Set.empty)
