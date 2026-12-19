package com.histmersion
package domain.automation.agents

import domain.automation.agents.AgentTool.Contribution
import domain.kernel.principal.Principal
import operations.grant.{Authorizer, Grant}

import munit.FunSuite

final class LentToolsSuite extends FunSuite:
  private def holding(grants: Set[Grant.Name]): Authorizer =
    Authorizer(new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] = grants)

  test("a starter's read permissions are the reads its run token may lend, and nothing else"):
    assertEquals(
      LentTools.readable(holding(Set(Grant.LibraryRead.name, Grant.MediaRead.name)), Principal.Local),
      Set(Contribution.Read.Library, Contribution.Read.Media)
    )
    assertEquals(
      LentTools.readable(
        holding(
          Set(Grant.LibraryRead.name, Grant.ResearchRead.name, Grant.CatalogueRead.name, Grant.MediaRead.name)
        ),
        Principal.Local
      ),
      Contribution.Read.values.toSet
    )
    assertEquals(
      LentTools.readable(holding(Set(Grant.LibraryWrite.name, Grant.SettingsRead.name)), Principal.Local),
      Set.empty[Contribution.Read]
    )
