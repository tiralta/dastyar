package ir.dastyar.agent

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** 2.32.52: the reports repo moved to the tiralta org; a stale owner name 301s on PUT and silently drops every report. */
class Policy23251Test {
    @Test fun reportsRepoIsCurrentOrg() {
        assertEquals("tiralta/hamzad-reports", ProblemReport.REPO)
    }

    @Test fun noStaleOrgInReportPaths() {
        val src = File("src/main/java/ir/dastyar/agent")
        val bad = src.walkTopDown().filter { it.extension == "kt" }
            .filter { it.readText().contains("veloratrade/hamzad-reports") }.map { it.name }.toList()
        assertFalse("stale reports repo in $bad", bad.isNotEmpty())
    }
}
