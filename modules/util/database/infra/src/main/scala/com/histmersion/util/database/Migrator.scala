package com.histmersion
package util.database

import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{connect, sql}
import org.flywaydb.core.Flyway
import org.flywaydb.core.api.{ClassProvider, Location, MigrationVersion, ResourceProvider}
import org.flywaydb.core.api.migration.JavaMigration
import org.flywaydb.core.api.resource.LoadableResource
import org.flywaydb.core.internal.resource.classpath.ClassPathResource

import java.nio.charset.StandardCharsets
import java.util.Collection
import javax.sql.DataSource

import scala.io.Source
import scala.jdk.CollectionConverters.*

object Migrator:
  private val location = "db/migration"
  private val adopted = "116"
  private[database] def indexOnly: Set[String] = Set("117")

  def derivedOnly: Map[String, Vector[Schema.Table]] =
    Map("120" -> Vector(Schema.Table("source_places"), Schema.Table("source_place_labels")))

  def lastDataChange(applied: Schema.Version): Schema.Version =
    names
      .map(number)
      .filterNot(indexOnly.contains)
      .filterNot(derivedOnly.contains)
      .filterNot(version => MigrationVersion.fromVersion(version).isNewerThan(Schema.Version.text(applied)))
      .lastOption
      .map(Schema.Version.written)
      .getOrElse(applied)

  private[database] def number(name: String): String = name.drop(1).takeWhile(_.isDigit)

  def known: Schema.Version =
    names
      .map(number)
      .maxByOption(MigrationVersion.fromVersion)
      .map(Schema.Version.written)
      .getOrElse(Schema.Version("0"))

  def compatible(found: Option[Schema.Version]): Either[Problems, Schema.Version] =
    found match
      case None => Left(NonEmptyVector.one(DatabaseProblem.SchemaBehind(Schema.Version("0"), Schema.Version("116"))))
      case Some(version) =>
        val stated = MigrationVersion.fromVersion(Schema.Version.text(version))
        if !stated.isAtLeast(adopted) then
          Left(NonEmptyVector.one(DatabaseProblem.SchemaBehind(found = version, required = Schema.Version("116"))))
        else if stated.isNewerThan(Schema.Version.text(known)) then
          Left(NonEmptyVector.one(Replacement.Refused.SchemaAhead(found = version, known = known)))
        else Right(version)

  def migrate(pool: DataSource): Either[Problems, Schema.Version] =
    ensureQueryRole(pool)
    val flyway = configured(pool)
    Option(flyway.info().current()).map(_.getVersion) match
      case Some(found) if !found.isAtLeast(adopted) =>
        Left(
          NonEmptyVector.one(DatabaseProblem.SchemaBehind(found = versionOf(found), required = Schema.Version("116")))
        )
      case _ =>
        val _ = flyway.migrate()
        Right(Option(flyway.info().current()).map(info => versionOf(info.getVersion)).getOrElse(Schema.Version("0")))

  private[database] def ensureQueryRole(pool: DataSource): Unit =
    connect(pool) {
      val _ = sql"""DO $$$$
                    BEGIN
                      IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'histmersion_query') THEN
                        CREATE ROLE histmersion_query LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION;
                      END IF;
                    EXCEPTION WHEN duplicate_object OR unique_violation OR insufficient_privilege THEN
                      NULL;
                    END
                    $$$$""".update.run()
      val _ = sql"""DO $$$$
                    BEGIN
                      IF NOT EXISTS (SELECT 1 FROM pg_db_role_setting s JOIN pg_roles r ON r.oid = s.setrole
                                     WHERE r.rolname = 'histmersion_query' AND s.setdatabase = 0
                                       AND 'default_transaction_read_only=on' = ANY (s.setconfig)
                                       AND 'search_path=public' = ANY (s.setconfig)) THEN
                        ALTER ROLE histmersion_query SET default_transaction_read_only = on;
                        ALTER ROLE histmersion_query SET search_path = public;
                      END IF;
                    EXCEPTION WHEN undefined_object OR unique_violation OR insufficient_privilege OR internal_error THEN
                      NULL;
                    END
                    $$$$""".update.run()
    }

  private[database] def configured(pool: DataSource): Flyway =
    Flyway
      .configure()
      .dataSource(pool)
      .locations(s"classpath:$location")
      .resourceProvider(Index)
      .javaMigrationClassProvider(NoJavaMigrations)
      .baselineOnMigrate(false)
      .loggers("slf4j")
      .load()

  private def versionOf(version: MigrationVersion): Schema.Version = Schema.Version.written(version.getVersion)

  private def loader: ClassLoader = Migrator.getClass.getClassLoader

  private[database] def names: List[String] =
    val index = Source.fromResource(s"$location/index.txt", loader)
    try index.getLines().map(_.trim).filter(_.nonEmpty).toList
    finally index.close()

  private def migration(name: String): LoadableResource =
    ClassPathResource(Location.fromPath("classpath:", location), s"$location/$name", loader, StandardCharsets.UTF_8)

  private object NoJavaMigrations extends ClassProvider[JavaMigration]:
    def getClasses: Collection[Class[? <: JavaMigration]] = Vector.empty[Class[? <: JavaMigration]].asJavaCollection

  private object Index extends ResourceProvider:
    private def all: List[LoadableResource] = names.map(migration)

    def getResource(name: String): LoadableResource =
      all.find(resource => resource.getAbsolutePath == name || resource.getFilename == name).orNull

    def getResources(prefix: String, suffixes: Array[String]): Collection[LoadableResource] =
      all
        .filter(resource => resource.getFilename.startsWith(prefix) && suffixes.exists(resource.getFilename.endsWith))
        .map(resource => resource: LoadableResource)
        .asJavaCollection
