package org.aprserj64

import java.nio.file.Files
import kotlin.test.*

class LegacyLoginTest {
    @Test fun previewFolderSafeMergeAndRoundTrip() {
        val home=Files.createTempDirectory("migration").also(PortableHome::prepare)
        val file=home.resolve("APRSISCE.xml")
        val xml="""<APRSISCE><CallSign>N1ABC-08</CallSign><APRSISPort>@bad</APRSISPort>
          <Password>invalid</Password><Symbol.Table>/</Symbol.Table><Symbol.Symbol>></Symbol.Symbol>
          <Comment>Field test</Comment><Stations.MaxAge>120</Stations.MaxAge><View.Metric.Distance>1</View.Metric.Distance>
          <RFPort Name="VHF"><Protocol>Simply(KISS)</Protocol><Device>COM12:9600,N,8,1</Device><Enabled>1</Enabled><XmitEnabled>0</XmitEnabled></RFPort>
          <RFPort Name="Bad"><Protocol>Unknown</Protocol></RFPort></APRSISCE>"""
        Files.writeString(file,xml)
        val plan=previewLegacy(home,emptyList(),emptyList())
        assertEquals("N1ABC-8",plan.login.call)
        assertTrue(plan.login.receiveOnly)
        assertEquals("metric",plan.changes["display.units"])
        assertEquals("false",plan.ports.single().getProperty("enabled"))
        assertEquals("false",plan.ports.single().getProperty("transmit"))
        assertTrue(previewLegacy(file,plan.ports,emptyList()).ports.isEmpty())
        val store=SettingsStore(home)
        store.ports=plan.ports;store.values.putAll(plan.changes);store.save()
        assertEquals("COM12",SettingsStore(home).ports.single().getProperty("device"))
        assertEquals(xml,Files.readString(file))
        Files.copy(file,home.resolve("APRSIS32.xml"))
        assertFails {legacyFile(home)}
    }
    private fun profile(xml:String): LegacyLogin {
        val file=Files.createTempFile("legacy-login",".xml")
        return try {Files.writeString(file,xml);readLegacyLogin(file)} finally {Files.delete(file)}
    }
    @Test fun importsStationAndIgnoresNestedFields() {
        val p=profile("<APRSISCE><Port><Password>bad</Password></Port><CallSign>n1abc-04</CallSign><Password>12345</Password><APRSISPort>@localhost:14580</APRSISPort><Latitude>42</Latitude><Longitude>-71</Longitude></APRSISCE>")
        assertEquals("N1ABC-4",p.call);assertEquals("12345",p.pass);assertFalse(p.receiveOnly)
        assertEquals("localhost:14580",p.endpoint);assertEquals(42.0,p.latitude);assertEquals(-71.0,p.longitude)
    }
    @Test fun honorsReceiveOnlyAndRejectsUnsafeOrInvalidDocuments() {
        for(extra in listOf("<Password/>","<Password>-1</Password>","<Password>123</Password><APRSIS.XmitEnabled>0</APRSIS.XmitEnabled>"))
            assertTrue(profile("<APRSISCE><CallSign>N1ABC</CallSign>$extra</APRSISCE>").receiveOnly)
        assertFails {profile("<APRSISCE><CallSign>NOCALL</CallSign></APRSISCE>")}
        assertFails {profile("<!DOCTYPE APRSISCE [<!ENTITY e SYSTEM 'file:///unused'>]><APRSISCE><CallSign>&e;</CallSign></APRSISCE>")}
    }
}
