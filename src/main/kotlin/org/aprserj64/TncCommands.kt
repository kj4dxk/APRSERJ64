// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

/** Binary commands remain portable ASCII TOML strings, e.g. hex:C0 FF C0. */
internal fun tncCommandBytes(text:String):ByteArray {
 if(!text.startsWith("hex:",ignoreCase=true))return text.toByteArray(Charsets.US_ASCII)
 val value=text.substring(4).filterNot {it.isWhitespace()}
 require(value.isNotEmpty() && value.length%2==0 && value.all {it.digitToIntOrNull(16)!=null}) {"Invalid hexadecimal TNC command"}
 return value.chunked(2).map {it.toInt(16).toByte()}.toByteArray()
}
internal fun hasKissExit(commands:List<String>)=commands.any {
 val bytes=tncCommandBytes(it.substringBefore('|'))
 bytes.asList().windowed(3).any {part->part==listOf(0xc0.toByte(),0xff.toByte(),0xc0.toByte())}
}
