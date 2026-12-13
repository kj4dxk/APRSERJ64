// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable internal fun HelpArea(help:String,modifier:Modifier=Modifier,enabled:Boolean=true,content:@Composable ()->Unit) =
 org.aprserjui.HelpArea(help,modifier,enabled,content)

@Composable internal fun HelpText(text:String,modifier:Modifier=Modifier,color:Color=Color.Unspecified,
 fontSize:TextUnit=TextUnit.Unspecified,fontWeight:FontWeight?=null,fontFamily:FontFamily?=null,
 textAlign:TextAlign?=null,maxLines:Int=Int.MAX_VALUE,overflow:TextOverflow=TextOverflow.Clip,
 style:TextStyle=LocalTextStyle.current,help:String=UiHelp.indicator(text)) =
 org.aprserjui.HelpText(text,modifier,color,fontSize,fontWeight,fontFamily,textAlign,maxLines,overflow,style,help,highContrast=LocalHighContrast.current)

@Composable internal fun HelpButton(help:String,onClick:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true,
 contentPadding:PaddingValues=ButtonDefaults.ContentPadding,fill:Boolean=false,content:@Composable RowScope.()->Unit) =
 org.aprserjui.HelpButton(help,onClick,modifier,enabled,contentPadding,fill,content)

@Composable internal fun HelpOutlinedButton(help:String,onClick:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true,
 contentPadding:PaddingValues=ButtonDefaults.ContentPadding,fill:Boolean=false,content:@Composable RowScope.()->Unit) =
 org.aprserjui.HelpOutlinedButton(help,onClick,modifier,enabled,contentPadding,fill,content)

@Composable internal fun HelpTextButton(help:String,onClick:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true,
 contentPadding:PaddingValues=ButtonDefaults.TextButtonContentPadding,fill:Boolean=false,content:@Composable RowScope.()->Unit) =
 org.aprserjui.HelpTextButton(help,onClick,modifier,enabled,contentPadding,fill,content)

@Composable internal fun HelpMenuItem(help:String,onClick:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true,content:@Composable RowScope.()->Unit) =
 org.aprserjui.HelpMenuItem(help,onClick,modifier,enabled,content)

@Composable internal fun HelpField(help:String,value:String,onValueChange:(String)->Unit,modifier:Modifier=Modifier,
 enabled:Boolean=true,readOnly:Boolean=false,label:(@Composable ()->Unit)?=null,placeholder:(@Composable ()->Unit)?=null,
 isError:Boolean=false,visualTransformation:VisualTransformation=VisualTransformation.None,singleLine:Boolean=false,maxLines:Int=Int.MAX_VALUE,
 fill:Boolean=false) =
 org.aprserjui.HelpField(help,value,onValueChange,modifier,enabled,readOnly,label,placeholder,isError,visualTransformation,singleLine,maxLines,fill)

@Composable internal fun HelpCheckbox(help:String,checked:Boolean,onCheckedChange:((Boolean)->Unit)?,modifier:Modifier=Modifier,enabled:Boolean=true) =
 org.aprserjui.HelpCheckbox(help,checked,onCheckedChange,modifier,enabled)

@Composable internal fun HelpSwitch(help:String,checked:Boolean,onCheckedChange:((Boolean)->Unit)?,modifier:Modifier=Modifier,enabled:Boolean=true) =
 org.aprserjui.HelpSwitch(help,checked,onCheckedChange,modifier,enabled)
