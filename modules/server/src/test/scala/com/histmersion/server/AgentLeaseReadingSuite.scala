package com.histmersion
package server

import api.data.diagnostics.AboutView
import domain.automation.agents.{Lease, LeaseService}
import domain.kernel.entity.IdSource
import kernel.boundary.text.Show.shown
import util.database.SharedMemory

import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}

final class AgentLeaseReadingSuite extends FunSuite:
  private def at(instant: String): Clock = Clock.fixed(Instant.parse(instant), ZoneOffset.UTC)
  private def owners: RunOwners = RunOwners(IdSource.counting(Instant.parse("2026-12-30T09:00:00Z")))
  private def minute: Lease.Ttl = Lease.Ttl.of(Duration.ofMinutes(1))

  test("About names the server holding the agent lease, and says when the lease has run out"):
    val leases = LeaseService.InMemory(SharedMemory().cell(Map.empty), at("2026-12-30T10:00:00Z"))
    assert(leases.claim(Lease.Name.agents, Lease.Owner("zq-host"), minute).isRight)
    val held = AgentLeaseReading(Some(leases), owners, at("2026-12-30T10:00:30Z")).held
    assertEquals(held.map(_.map(_.owner.shown)), Right(Some("zq-host")))
    assertEquals(held.map(_.map(_.expired)), Right(Some(AboutView.About.Flag(literal = false))))
    assertEquals(held.map(_.map(_.thisServer)), Right(Some(AboutView.About.Flag(literal = false))))
    val later = AgentLeaseReading(Some(leases), owners, at("2026-12-30T10:05:00Z")).held
    assertEquals(later.map(_.map(_.expired)), Right(Some(AboutView.About.Flag(literal = true))))

  test("a lease this server's supervisor claimed is marked as this server's"):
    val mine = owners
    val leases = LeaseService.InMemory(SharedMemory().cell(Map.empty), at("2026-12-30T10:00:00Z"))
    assert(leases.claim(Lease.Name.agents, mine.fresh, minute).isRight)
    val held = AgentLeaseReading(Some(leases), mine, at("2026-12-30T10:00:10Z")).held
    assertEquals(held.map(_.map(_.thisServer)), Right(Some(AboutView.About.Flag(literal = true))))

  test("a server that runs no agents reads no lease"):
    assertEquals(AgentLeaseReading(None, owners, at("2026-12-30T10:00:00Z")).held, Right(None))
