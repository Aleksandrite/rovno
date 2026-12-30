package ru.rovno.finance

import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager

internal const val DEFAULT_GROUP="Строим бюджет 🧱"
internal fun MainActivity.groupInfo(chat:Sheet,name:String,rename:(String)->Unit,
                                    restart:()->Unit,delete:()->Unit) {
    val info=Sheet(this,"О группе",groupPanel=true)
    val body=info.body
    body.put(label("🏗️",48,ink,false,Gravity.CENTER).apply {
        chatSymbols("🏗️")
        background=ChatStyle.panel(0xff415171.toInt(),0xff282c3a.toInt(),29,0x44cbd9ff)
    },81.dp,81.dp,align=Gravity.CENTER_HORIZONTAL)
    body.put(label(name,21,ChatStyle.text,false,Gravity.CENTER).financeFont(710).apply {
        chatSymbols(name)
    },top=13)
    body.put(label("4 участника",13,ChatStyle.secondary,false,Gravity.CENTER).financeFont(550),top=5)
    val actions=body.put(row(),top=23)
    fun item(title:String,res:Int,color:Int=ChatStyle.accent,act:()->Unit) {
        val tile=actions.put(column().apply {
            gravity=Gravity.CENTER
            background=ChatStyle.action(color==ChatStyle.danger)
            tap(act)
        },0,80.dp,1f,left=if(actions.childCount==0) 0 else 7)
        tile.put(icon(res,color,24),24.dp,24.dp,align=Gravity.CENTER_HORIZONTAL)
        tile.put(figure(title,12,color,Gravity.CENTER).financeFont(650).apply { pad(3,0); single() },top=9)
    }
    item("Переименовать",R.drawable.ic_edit) {
        val editor=Sheet(this,"Переименовать группу")
        val field=editor.body.put(input("Название группы",name,limit=32),top=12)
        field.selectAll()
        editor.action("Сохранить") {
            val value=field.value.trim()
            if(value.isEmpty()) field.invalid("Введите название группы")
            else {
                getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(field.windowToken,0)
                if(value!=name) rename(value)
                info.closeAnimated()
                editor.closeAnimated()
            }
        }
        editor.show()
    }
    item("Заново",R.drawable.ic_chat_restart) {
        info.close()
        restart()
    }
    item("Удалить чат",R.drawable.ic_delete,ChatStyle.danger) {
        confirm("Удалить чат?","История переписки и установленный лимит за этот период будут удалены. Это действие нельзя отменить.","Удалить") {
            info.close()
            delete()
        }
    }
    body.put(label("Участники",14,0xffb1b8cf.toInt()).financeFont(680),top=24)
    fun member(avatar:View,title:String,status:String,online:Boolean=true) {
        if(online) body.put(View(this).apply { setBackgroundColor(0x10ffffff) },fill,1.dp,top=10,left=57)
        val row=body.put(row(),top=if(online) 10 else 16)
        row.put(avatar,44.dp,44.dp)
        val text=row.put(column(),0,wrap,1f,left=13)
        text.put(label(title,15,ChatStyle.text).financeFont(650))
        text.put(label(status,13,ChatStyle.secondary).financeFont(535).apply {
            if(online) {
                compoundDrawablePadding=6.dp
                setCompoundDrawables(shape(0xff74dbb0.toInt(),3).apply { setBounds(0,0,6.dp,6.dp) },null,null,null)
            }
        },top=2)
    }
    member(label("👑",25,ink,false,Gravity.CENTER).apply {
        chatSymbols("👑")
        background=ChatStyle.avatar(0xffffda8b.toInt(),true)
    },"Босс (Вы)","Владелец группы",false)
    for(mode in SpendingMode.entries) member(chatAvatar(mode,true),mode.title,"В сети")
    if(android.os.Build.VERSION.SDK_INT>=31) {
        val target=chat.content
        val blur=7.dp.toFloat()
        target.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(blur,blur,android.graphics.Shader.TileMode.CLAMP))
        info.onDismiss { target.setRenderEffect(null) }
    }
    info.show()
}
