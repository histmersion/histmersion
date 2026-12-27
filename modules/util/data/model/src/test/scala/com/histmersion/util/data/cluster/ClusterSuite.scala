package com.histmersion
package util.data.cluster

import domain.kernel.problem.Outcome
import util.database.DatabaseSettings
import util.process.ExitCode

import munit.FunSuite

final class ClusterSuite extends FunSuite:
  private val port = Cluster.Port(5433)
  private val other = Cluster.Port(5434)
  private val bundled = Cluster.Major(18)
  private val older = Cluster.Major(17)

  private val contents: Vector[Cluster.Contents] = Vector(
    Cluster.Contents.Absent,
    Cluster.Contents.Initialised(bundled),
    Cluster.Contents.Initialised(older),
    Cluster.Contents.Foreign
  )
  private val servers: Vector[Cluster.Server] = Vector(
    Cluster.Server.Stopped,
    Cluster.Server.Running(Some(port)),
    Cluster.Server.Running(Some(other)),
    Cluster.Server.Running(None)
  )
  private val listeners: Vector[Cluster.Listener] = Vector(Cluster.Listener.Silent, Cluster.Listener.Answering)
  private val everyFact: Vector[Cluster.Facts] =
    for
      found <- contents
      server <- servers
      listener <- listeners
    yield Cluster.Facts(found, server, listener)

  private def planned(facts: Cluster.Facts) = Cluster.plan(facts, bundled = bundled, port = port)

  test("a data directory of another major version is refused whatever else is found, and never started"):
    everyFact.filter(_.contents == Cluster.Contents.Initialised(older)).foreach { facts =>
      assertEquals(planned(facts), Left(Cluster.Refused.IncompatibleMajor(found = older, bundled = bundled)), facts)
    }

  test("a directory that is no cluster is refused, never initialised over"):
    everyFact.filter(_.contents == Cluster.Contents.Foreign).foreach { facts =>
      assertEquals(planned(facts), Left(Cluster.Refused.NotAClusterDirectory), facts)
    }

  test("only an absent cluster is initialised, and initialising is always followed by a start"):
    everyFact.foreach { facts =>
      planned(facts).foreach { steps =>
        if steps.contains(Cluster.Step.Initialise) then
          assertEquals(facts.contents, Cluster.Contents.Absent, facts)
          assertEquals(steps, Vector(Cluster.Step.Initialise, Cluster.Step.Start), facts)
      }
    }

  test("every plan ends with exactly one running server: started or adopted"):
    everyFact.foreach { facts =>
      planned(facts).foreach { steps =>
        assertEquals(steps.count(step => step == Cluster.Step.Start || step == Cluster.Step.Adopt), 1, facts)
        assert(steps.lastOption.exists(step => step == Cluster.Step.Start || step == Cluster.Step.Adopt), facts)
      }
    }

  test("our cluster already running on the configured port is adopted, never started twice"):
    everyFact
      .filter(facts => facts.server == Cluster.Server.Running(Some(port)))
      .filter(facts =>
        facts.contents == Cluster.Contents.Absent || facts.contents == Cluster.Contents.Initialised(bundled)
      )
      .foreach(facts => assertEquals(planned(facts), Right(Vector(Cluster.Step.Adopt)), facts))

  test("our cluster running on another port is refused"):
    assertEquals(
      planned(
        Cluster
          .Facts(Cluster.Contents.Initialised(bundled), Cluster.Server.Running(Some(other)), Cluster.Listener.Silent)
      ),
      Left(Cluster.Refused.RunningOnAnotherPort(Some(other), port))
    )
    assertEquals(
      planned(
        Cluster.Facts(Cluster.Contents.Initialised(bundled), Cluster.Server.Running(None), Cluster.Listener.Answering)
      ),
      Left(Cluster.Refused.RunningOnAnotherPort(None, port))
    )

  test("a port another server answers on is refused while our cluster is stopped"):
    Vector(Cluster.Contents.Absent, Cluster.Contents.Initialised(bundled)).foreach { found =>
      assertEquals(
        planned(Cluster.Facts(found, Cluster.Server.Stopped, Cluster.Listener.Answering)),
        Left(Cluster.Refused.PortTakenByAnotherServer(port))
      )
    }

  test("a stopped cluster on a silent port is started, an absent one initialised first"):
    assertEquals(
      planned(Cluster.Facts(Cluster.Contents.Initialised(bundled), Cluster.Server.Stopped, Cluster.Listener.Silent)),
      Right(Vector(Cluster.Step.Start))
    )
    assertEquals(
      planned(Cluster.Facts(Cluster.Contents.Absent, Cluster.Server.Stopped, Cluster.Listener.Silent)),
      Right(Vector(Cluster.Step.Initialise, Cluster.Step.Start))
    )

  test("a stop that fails fast becomes immediate, and the escalation ends there"):
    assertEquals(Cluster.Stop.after(Cluster.Stop.Fast, ExitCode.Success), None)
    assertEquals(Cluster.Stop.after(Cluster.Stop.Fast, ExitCode(1)), Some(Cluster.Stop.Immediate))
    Vector(ExitCode.Success, ExitCode(1), ExitCode(3)).foreach { exit =>
      assertEquals(Cluster.Stop.after(Cluster.Stop.Immediate, exit), None)
    }

  test("pg_isready: accepting and rejecting connections both mean a server answers"):
    assertEquals(Cluster.Listener.answered(ExitCode(0)), Cluster.Listener.Answering)
    assertEquals(Cluster.Listener.answered(ExitCode(1)), Cluster.Listener.Answering)
    assertEquals(Cluster.Listener.answered(ExitCode(2)), Cluster.Listener.Silent)
    assertEquals(Cluster.Listener.answered(ExitCode(3)), Cluster.Listener.Silent)

  test("the major version is read from PG_VERSION and from pg_ctl --version"):
    assertEquals(Cluster.Major.written(Cluster.Text.of("18\n")), Some(bundled))
    assertEquals(Cluster.Major.written(Cluster.Text.of("eighteen")), None)
    assertEquals(Cluster.Major.reported(Cluster.Text.of("pg_ctl (PostgreSQL) 18.6\n")), Some(bundled))
    assertEquals(Cluster.Major.reported(Cluster.Text.of("pg_ctl (PostgreSQL) 9.6.24")), Some(Cluster.Major(9)))
    assertEquals(Cluster.Major.reported(Cluster.Text.of("pg_ctl 18.6")), None)

  test("the running cluster's port is the fourth line of postmaster.pid"):
    val pid = "4242\n/data/pg\n1766700000\n5433\n\n127.0.0.1\n  1234567  65536\nready   \n"
    assertEquals(Cluster.listening(Cluster.Text.of(pid)), Some(port))
    assertEquals(Cluster.listening(Cluster.Text.of("4242\n/data/pg\n")), None)

  test("only a loopback URL on the bundled port is supervised"):
    def supervision(url: String) =
      Cluster.supervision(DatabaseSettings.Url.lift.carried(Cluster.Text.of(url)), port)
    Vector(
      "jdbc:postgresql://127.0.0.1:5433/histmersion",
      "jdbc:postgresql://localhost:5433/histmersion?ssl=false",
      "jdbc:postgresql://[::1]:5433/histmersion",
      "jdbc:postgresql://LOCALHOST:5433/other"
    ).foreach(url => assertEquals(supervision(url), Cluster.Supervision.Supervised, url))
    Vector(
      "jdbc:postgresql://127.0.0.1:55473/histmersion_test",
      "jdbc:postgresql://127.0.0.1/histmersion",
      "jdbc:postgresql://db.example.org:5433/histmersion",
      "jdbc:postgresql:histmersion",
      "jdbc:mysql://127.0.0.1:5433/histmersion"
    ).foreach(url => assertEquals(supervision(url), Cluster.Supervision.External, url))

  test("the server's options: the port, loopback only, no socket directory, then the tuning"):
    val settings = Vector(
      Tuning.Setting(Tuning.Setting.Name.of("shared_buffers"), Tuning.Setting.Value.of("1GB")),
      Tuning.Setting(Tuning.Setting.Name.of("max_connections"), Tuning.Setting.Value.of("100"))
    )
    assertEquals(
      Cluster.Text.said(Cluster.options(port, settings)),
      "-p 5433 -c listen_addresses=127.0.0.1 -c unix_socket_directories='' -c shared_buffers=1GB -c max_connections=100"
    )

  test("a log's last window starts where it ends inside the file and never reaches before its first byte"):
    assertEquals(
      Cluster.Bytes.last(Cluster.Bytes(10000L), Cluster.Bytes(4096L)),
      (Cluster.Bytes(5904L), Cluster.Bytes(4096L))
    )
    assertEquals(
      Cluster.Bytes.last(Cluster.Bytes(4096L), Cluster.Bytes(4096L)),
      (Cluster.Bytes(0L), Cluster.Bytes(4096L))
    )
    assertEquals(
      Cluster.Bytes.last(Cluster.Bytes(100L), Cluster.Bytes(4096L)),
      (Cluster.Bytes(0L), Cluster.Bytes(100L))
    )
    assertEquals(Cluster.Bytes.last(Cluster.Bytes(0L), Cluster.Bytes(4096L)), (Cluster.Bytes(0L), Cluster.Bytes(0L)))

  test("a log's tail keeps its last lines in order, and all of a shorter one"):
    val log = Cluster.Text.of("one\ntwo\nthree\nfour\n")
    assertEquals(Cluster.Text.said(Cluster.Lines.last(log, Cluster.Lines(2))), "three\nfour")
    assertEquals(Cluster.Text.said(Cluster.Lines.last(log, Cluster.Lines(9))), "one\ntwo\nthree\nfour")
    assertEquals(Cluster.Text.said(Cluster.Lines.last(Cluster.Text.of(""), Cluster.Lines(3))), "")

  test("a refused start says the log's tail"):
    val refused =
      Cluster.Refused.StartFailed(ExitCode(1), Cluster.Text.of("FATAL:  could not create any TCP/IP sockets"))
    assert(refused.toString.contains("could not create any TCP/IP sockets"), refused.toString)
    assertEquals(refused.outcome, Outcome.Unavailable)
