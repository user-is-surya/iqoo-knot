package com.codefathers.knot.act

import com.codefathers.knot.act.fill.FieldClassifier
import com.codefathers.knot.act.fill.FieldInfo
import com.codefathers.knot.act.fill.Personas
import com.codefathers.knot.act.fill.Profile
import com.codefathers.knot.act.fill.Slot
import org.junit.Assert.assertEquals
import org.junit.Test

class PersonasTest {
    private val personal = Profile(label = "Personal", name = "Surya B", email = "me@home.in")
    private val work = Profile(label = "Work", name = "Surya B", email = "surya@company.com", company = "Acme")
    private val college = Profile(label = "College", name = "Surya B", email = "surya@college.ac.in", roll = "21CS001", apps = listOf("unstop.com"))
    private val all = listOf(personal, work, college)

    @Test fun firstPersonaByDefault() = assertEquals("Personal", Personas.pick(all, "com.spotify.music", null).label)
    @Test fun workAppsGetWork() = assertEquals("Work", Personas.pick(all, "com.microsoft.teams", null).label)
    @Test fun jobSiteGetsWork() = assertEquals("Work", Personas.pick(all, "com.android.chrome", "www.naukri.com").label)
    @Test fun collegeDomainGetsCollege() = assertEquals("College", Personas.pick(all, null, "erp.psgtech.ac.in").label)
    @Test fun linkedSiteWins() = assertEquals("College", Personas.pick(all, "com.android.chrome", "unstop.com").label)
    @Test fun linkedSubdomainWins() = assertEquals("College", Personas.pick(all, null, "www.app.unstop.com").label)
    @Test fun noWorkPersonaFallsBack() = assertEquals("Personal", Personas.pick(listOf(personal), "com.slack", null).label)
    @Test fun emptyPersonaNeverBeatsFilled() =
        assertEquals("Personal", Personas.pick(listOf(personal, Profile(label = "Work")), "com.slack", null).label)

    @Test fun companyAndJobBoxes() {
        assertEquals(Slot.Company, FieldClassifier.classify(FieldInfo(hint = "Company name")))
        assertEquals(Slot.Company, FieldClassifier.classify(FieldInfo(label = "Organisation")))
        assertEquals(Slot.JobTitle, FieldClassifier.classify(FieldInfo(hint = "Designation")))
        assertEquals(null, FieldClassifier.classify(FieldInfo(hint = "Company email")))
        assertEquals("Acme", work.value(Slot.Company))
    }
}
