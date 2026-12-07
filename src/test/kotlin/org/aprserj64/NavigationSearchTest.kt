// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import kotlin.test.*

class NavigationSearchTest {
 @Test fun everySettingsPageHasSearchTagsAndIndexesItsControls() {
  for(page in settingsSections) {
   assertTrue(page.keywords.isNotBlank(),page.id)
   val destination="settings:${page.id}"
   assertTrue(navigationResults(page.title).any {it.id==destination},page.title)
   for(field in searchFieldsFor(page.id)) {
    for(term in listOf(field.key,field.label)+field.choices+field.choices.map {settingChoiceLabel(field,it)})
     assertTrue(navigationResults(term).any {it.id==destination},"$destination: $term")
   }
  }
 }
 @Test fun operatorVocabularyFindsTheRelevantWorkspace() {
  val expected=mapOf("corner pegging" to "settings:Beacon","odometer" to "settings:Beacon",
   "foxhunt" to "settings:Tactical","wxnow.txt" to "settings:Weatherstation",
   "dead reckoning" to "settings:Tactical","8N1" to "action:ports",
   "no internet" to "settings:Offline","geocoder" to "settings:Services",
   "co-follow" to "settings:Multitrack")
  for((term,id) in expected)
   assertEquals(id,navigationResults(term).first().id,term)
 }
 @Test fun fullFeedAliasesLeadToRecordingSettings() {
  for(query in listOf("full feed"," IS ","database","db","FULL   FEED","APRS-IS"))
   assertEquals("settings:FullFeed",navigationResults(query).first().id,query)
  assertTrue(navigationResults("IS").any {it.id=="action:disconnect"})
 }
 @Test fun stationIdentityIsDiscoverableInPlainLanguage() {
  for(query in listOf("call","callsign","my call","my callsign","call sign","change my callsign","passcode","pass code","password","SSID","N0CALL-13")) {
   assertEquals("action:connection",navigationResults(query,"N0CALL-13").first().id,query)
  }
 }
 @Test fun searchIncludesSettingsToolsAndMenuActions() {
  val maps=navigationResults("map").map {it.id}
  assertTrue("settings:Map" in maps);assertTrue("tools:Offline" in maps)
  assertTrue(navigationResults("packet").any {it.id=="action:packets"})
  assertTrue(navigationResults("baud").any {it.id=="settings:Position"})
  assertTrue(navigationResults("telemetry").map {it.id}.containsAll(listOf("settings:Telemetry","tools:Telemetry")))
  for(query in listOf("update","upgrade","check for updates"))
   assertTrue(navigationResults(query).any {it.id=="action:update"},query)
  assertTrue(navigationResults("update").any {it.id=="settings:Updates"})
  assertTrue(navigationResults("unmatchableword").isEmpty())
 }
}
