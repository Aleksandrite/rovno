package ru.rovno.finance

import android.view.Gravity
import android.view.View

internal const val DEFAULT_GROUP="Строим бюджет 🧱"
internal fun MainActivity.groupInfo(chat:Sheet,name:String,rename:(String)->Unit,
                                    restart:()->Unit,delete:()->Unit) {
    val info=Sheet(this,"О группе")
    val body=info.body
    body.put(label("🏗️",42,ink,false,Gravity.CENTER).apply {
        background=shape(tint(blue,32),44)
    },88.dp,88.dp,align=Gravity.CENTER_HORIZONTAL)
    body.put(label(name,20,ink,true,Gravity.CENTER),top=10)
    body.put(label("4 участника",14,muted,false,Gravity.CENTER),top=4)
    val actions=body.put(row(),top=18)
    fun item(title:String,res:Int,color:Int=blue,act:()->Unit) {
        val tile=actions.put(column().apply {
            gravity=Gravity.CENTER
            background=shape(field,15)
            tap(act)
        },0,76.dp,1f,left=if(actions.childCount==0) 0 else 6)
        tile.put(icon(res,color,24),24.dp,24.dp,align=Gravity.CENTER_HORIZONTAL)
        tile.put(figure(title,13,color,Gravity.CENTER).apply { pad(3,0); single() },top=7)
    }
    item("Переименовать",R.drawable.ic_edit) {
        val editor=Sheet(this,"Переименовать группу")
        val field=editor.body.put(input("Название группы",name,limit=32),top=12)
        field.selectAll()
        editor.action("Сохранить") {
            val value=field.value.trim()
            if(value.isEmpty()) field.invalid("Введите название группы")
            else {
                editor.close()
                info.close()
                chat.heading.text=styledEmoji(value,chat.heading.textSize)
                rename(value)
            }
        }
        editor.show()
    }
    item("Заново",R.drawable.ic_repeat) {
        info.close()
        restart()
    }
    item("Удалить чат",R.drawable.ic_delete,coral) {
        confirm("Удалить чат?","История переписки и установленный лимит за этот период будут удалены. Это действие нельзя отменить.","Удалить") {
            info.close()
            delete()
        }
    }
    body.divider(20)
    body.put(label("Участники",15,blue,true),top=14)
    fun member(avatar:View,title:String,status:String) {
        val row=body.put(row(),top=13)
        row.put(avatar,44.dp,44.dp)
        val text=row.put(column(),0,wrap,1f,left=12)
        text.put(label(title,16,ink,true))
        text.put(label(status,13,muted),top=2)
    }
    member(label("👑",25,ink,false,Gravity.CENTER).apply {
        background=shape(0x24ffb53d,22)
    },"Босс (Вы)","Владелец группы")
    for(mode in SpendingMode.entries) {
        member(icon(mode.symbol,mode.color,23,44,tint(mode.color,30)),mode.title,"В сети")
    }
    info.show()
}
