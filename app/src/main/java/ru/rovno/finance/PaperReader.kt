package ru.rovno.finance

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import kotlin.math.*

/** Local PaddleOCR pipeline. First find text, then read the individual straightened
 * runs. Positions are retained until we can put the columns back into print order. */
internal class PaperReader(private val asset: (String) -> ByteArray) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private fun session(file:String) = OrtSession.SessionOptions().use {
        it.setIntraOpNumThreads(2)
        it.setInterOpNumThreads(1)
        it.setMemoryPatternOptimization(false)
        it.setCPUArenaAllocator(false)
        env.createSession(asset(file),it)
    }
    private val chars = listOf("") + String(asset("dict.txt"),Charsets.UTF_8).trimEnd('\n','\r').lines() + " "
    private var detector: OrtSession? = null
    private var reader: OrtSession? = null
    override fun close() {
        reader?.close()
        detector?.close()
        reader=null
        detector=null
    }

    private fun <T> run(session: OrtSession, w: Int, h: Int, data: FloatArray,
                        output:(FloatBuffer) -> T): T {
        val shape = longArrayOf(1,3,h.toLong(),w.toLong())
        return OnnxTensor.createTensor(env,FloatBuffer.wrap(data),shape).use { input ->
            session.run(mapOf(session.inputNames.first() to input)).use {
                output((it[0] as OnnxTensor).floatBuffer)
            }
        }
    }

    private class Photo(val data:ByteArray,val w:Int,val h:Int) {
        private fun at(i:Int) = data[i].toInt() and 255
        fun sample(x:Double,y:Double):Float {
            val a=x.coerceIn(0.0,w-1.00001)
            val b=y.coerceIn(0.0,h-1.00001)
            val i=b.toInt()*w+a.toInt()
            val u=(a-a.toInt()).toFloat()
            val v=(b-b.toInt()).toFloat()
            return (at(i)*(1-u)+at(i+1)*u)*(1-v)+(at(i+w)*(1-u)+at(i+w+1)*u)*v
        }
        fun rotate()=Photo(ByteArray(w*h) { i -> data[(h-1-i%h)*w+i/h] },h,w)
    }

    private data class Box(val x:Double,val y:Double,val w:Double,val h:Double,val slope:Double) {
        val left get()=x-w/2
        val right get()=x+w/2
        fun flip(width:Int,height:Int)=copy(x=width-1-x,y=height-1-y)
    }

    private fun detect(photo:Photo, side:Int): List<Box> {
        val scale=side.toDouble()/max(photo.w,photo.h)
        val w=max(32,(photo.w*scale/32).roundToInt()*32)
        val h=max(32,(photo.h*scale/32).roundToInt()*32)
        val sx=photo.w.toDouble()/w
        val sy=photo.h.toDouble()/h
        val n=w*h
        val data=FloatArray(n*3)
        for(y in 0 until h) for(x in 0 until w) {
            val lum=photo.sample((x+.5)*sx-.5,(y+.5)*sy-.5)/255
            val i=y*w+x
            data[i]=(lum-.485f)/.229f
            data[i+n]=(lum-.456f)/.224f
            data[i+2*n]=(lum-.406f)/.225f
        }
        val model=detector ?: session("v3-det.onnx").also { detector=it }
        val map=run(model,w,h,data) { out ->
            check(out.remaining()==n)
            FloatArray(n).also { out.get(it) }
        }
        val boxes=mutableListOf<Box>()
        val pixels=IntArray(n)
        val neighbors=intArrayOf(-w-1,-w,-w+1,-1,1,w-1,w,w+1)
        for(seed in map.indices) {
            if(map[seed]<.28f) continue
            var count=1
            var sum=map[seed]
            pixels[0]=seed
            map[seed]=0f
            var p=0
            var minX=w
            var maxX=0
            while(p<count) {
                val pos=pixels[p++]
                val x=pos%w
                minX=min(minX,x)
                maxX=max(maxX,x)
                for(delta in neighbors) {
                    val j=pos+delta
                    if(j !in map.indices || map[j]<.28f || abs(j%w-x)>1) continue
                    sum+=map[j]
                    map[j]=0f
                    pixels[count++]=j
                }
            }
            if(count<15 || sum/count<.48f || maxX-minX<3 || count>n/3) continue
            // Minimum-height parallelogram of a horizontal text run.
            val cx=(minX+maxX)/2.0
            var slope=0.0
            var cy=0.0
            var height=h.toDouble()
            for(step in -14..14) {
                val angle=step/64.0
                var lo=Double.MAX_VALUE
                var hi=-Double.MAX_VALUE
                for(i in 0 until count step max(1,count/1500)) {
                    val pos=pixels[i]
                    val ry=pos/w-(pos%w-cx)*angle
                    lo=min(lo,ry)
                    hi=max(hi,ry)
                }
                if(hi-lo+1<height || hi-lo+1==height && abs(angle)<abs(slope)) {
                    cy=(lo+hi)/2
                    height=hi-lo+1
                    slope=angle
                }
            }
            val width=maxX-minX+1.0
            val pad=.72*width*height/(width+height)
            boxes.add(Box((cx+.5)*sx-.5,(cy+.5)*sy-.5,(width+2*pad)*sx,
                (height+2*pad)*sy,slope*sy/sx))
        }
        return boxes
    }

    private data class Word(val box:Box,val text:String,val confidence:Double)
    private fun recognize(photo:Photo, box:Box, reverse:Boolean): Word {
        val w=(48*box.w/box.h).roundToInt().coerceIn(16,1440)
        val h=48
        val n=w*h
        val data=FloatArray(n*3)
        val dir=if(reverse) -1 else 1
        for(x in 0 until w) {
            val dx=((x+.5)/w-.5)*box.w*dir
            val y0=box.y+dx*box.slope
            for(y in 0 until h) {
                val v=photo.sample(box.x+dx,y0+((y+.5)/h-.5)*box.h*dir)/127.5f-1
                val i=x+y*w
                data[i]=v
                data[i+n]=v
                data[i+2*n]=v
            }
        }
        val model=reader ?: session("rec.onnx").also { reader=it }
        return run(model,w,h,data) { out ->
            var last=-1
            val text=StringBuilder()
            var score=0.0
            var length=0
            while(out.hasRemaining()) {
                var best=0
                var high=-1f
                for(i in chars.indices) {
                    val prob=out.get()
                    if(prob>high) { high=prob; best=i }
                }
                if(best!=0 && best!=last) {
                    text.append(chars[best])
                    score+=high
                    length++
                }
                last=best
            }
            Word(if(reverse) box.flip(photo.w,photo.h) else box, text.toString().trim(),score/max(1,length))
        }
    }

    private fun rows(words:List<Word>):String {
        val slopes=words.filter { it.box.w>it.box.h*4 }.map { it.box.slope }.sorted()
        val slope=slopes.getOrNull(slopes.size/2) ?: 0.0
        fun level(b:Box)=b.y-b.x*slope
        val rows=mutableListOf<MutableList<Word>>()
        for(word in words.sortedBy { level(it.box) }) {
            val line=rows.lastOrNull()
            val prev=line?.maxByOrNull { it.box.w }?.box
            if (prev==null || abs(level(word.box)-level(prev)) > .45*min(prev.h,word.box.h))
                rows.add(mutableListOf(word))
            else line.add(word)
        }
        return rows.joinToString("\n") { line -> line.sortedBy { it.box.x }.joinToString(" ") { it.text } }
    }

    fun read(gray:ByteArray,width:Int,height:Int,side:Int=1216):String {
        var photo=Photo(gray,width,height)
        if(width>height*1.14) photo=photo.rotate()
        var boxes=detect(photo,side)
        if(boxes.count{ it.h>it.w*1.8 } > boxes.count { it.w>it.h*1.8 }) {
            photo=photo.rotate()
            boxes=detect(photo,side)
        }
        val runs=boxes.filter { it.w>it.h*.65 && it.h>3 }.sortedByDescending { it.w }.take(280)
        if(runs.isEmpty())return ""
        val sample=runs.take(6)
        val up=sample.map { recognize(photo,it,false) }
        val down=if(up.map { it.confidence }.average()<.86 || width>height)
            sample.map { recognize(photo,it,true) } else emptyList()
        val reverse=down.sumOf { it.confidence } > up.sumOf { it.confidence }
        val words=(if(reverse) down else up)+runs.drop(sample.size).map { recognize(photo,it,reverse) }
        return rows(words.filter { it.text.isNotBlank() && it.confidence>=.48 })
    }
}
