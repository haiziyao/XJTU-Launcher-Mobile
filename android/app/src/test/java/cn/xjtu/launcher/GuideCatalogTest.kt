package cn.xjtu.launcher

import cn.xjtu.launcher.guides.guideCatalog
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideCatalogTest {
    @Test fun idsAreUniqueAndEndInAPositiveStepNumber() {
        val format = Regex("""[a-z][a-zA-Z0-9]*(?:\.[a-z][a-zA-Z0-9]*)+\.[1-9][0-9]*""")
        val seen = mutableSetOf<String>()
        for (tip in guideCatalog) {
            assertTrue("Blank guide ID on ${tip.page}", tip.id.isNotBlank())
            assertTrue("Invalid guide ID: ${tip.id}", format.matches(tip.id))
            assertTrue("Duplicate guide ID: ${tip.id}", seen.add(tip.id))
        }
    }

    @Test fun everyGuideHasAPageTitleAndInstructions() {
        for (tip in guideCatalog) {
            assertTrue("Missing page for ${tip.id}", tip.page.isNotBlank())
            assertTrue("Missing title for ${tip.id}", tip.title.isNotBlank())
            assertTrue("Missing instructions for ${tip.id}", tip.text.isNotBlank())
        }
    }

    @Test fun newGuidesKeepPublishedHistoryKeys() {
        // The keys are persisted on users' devices. Allow additions, reordering and copy edits.
        val published = buildSet<String> {
            fun firstSteps(scope: String, names: String) {
                names.split(' ').forEach { add("$scope.$it.1") }
            }
            firstSteps("home", "calendar widgets shortcuts search pins")
            firstSteps("schedule", "week add empty slots next")
            firstSteps("community", "feed chat catalog saved read write")
            add("community.feed.2")
            firstSteps("profile", "main appearance fonts avatar about")
            firstSteps("settings", "update")
            firstSteps("spaces.rooms", "map filters")
            firstSteps("spaces.library", "list map mine")
            firstSteps("life", "wallet bus bookings notice")
            add("life.wallet.2")
            add("life.bus.2")
            firstSteps("academic", "grades exams services mobile homework resources course attendance records punches")
            firstSteps("academic", "teachers departments drive usage folder")
            firstSteps("services", "selection venueProjects venueAvailability venueOrders fitnessNotices")
            firstSteps("services", "runningTerms runningRecords sportsEvents myEvents")
            firstSteps("services", "tasks agenda taskCounts overdue messages history unread")
            firstSteps("services", "categories myServices reservations leavePreview leaveHistory leaveWindow")
            firstSteps("campus", "search categories query")
            firstSteps("campus.operation", "enrollment mobileGrades termExams credits evaluations")
            firstSteps("campus.operation", "courses activities activity courseWork submissions attachment replay storage")
            firstSteps("campus.operation", "textbooks saveWork submitWork balance transactions coupons")
            firstSteps("campus.operation", "facilities venueRestrictions scanPermission orderDetails")
            firstSteps("campus.operation", "bookVenue cancelVenue sportsOrder")
            firstSteps("campus.operation", "fitnessPlans fitnessDates fitnessSlots fitnessClass fitnessBooking fitnessTips")
            firstSteps("campus.operation", "fitnessYears fitnessReport fitnessItem vision exemptionYears")
            firstSteps("campus.operation", "bookFitness cancelFitness fitnessExemption")
            firstSteps("campus.operation", "runningScore runningRules runningExemption sportsStudent sportsGrades sportsWork")
            firstSteps("campus.operation", "event registerEvent withdrawEvent")
            firstSteps("campus.operation", "openMessage uploadLeave applyLeave withdrawLeave cancelLeave")
        }
        val missing = published - guideCatalog.map { it.id }.toSet()
        assertTrue("Missing published guide IDs: $missing", missing.isEmpty())
    }
}
