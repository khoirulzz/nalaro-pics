package id.nalaro.pics

data class Cube(val size:Int,val rgb:FloatArray){
    companion object {
        fun parse(lines:Sequence<String>):Cube {
            var size=0; val rgb=ArrayList<Float>(); var domainMin=listOf(0f,0f,0f);var domainMax=listOf(1f,1f,1f)
            for(raw in lines){val line=raw.substringBefore('#').trim();if(line.isEmpty()||line.startsWith("TITLE"))continue;val t=line.split(Regex("\\s+"));when(t[0]){
                "LUT_3D_SIZE"->{require(size==0);size=t[1].toInt();require(size in 2..65)}
                "DOMAIN_MIN"->domainMin=t.drop(1).map{it.toFloat()}
                "DOMAIN_MAX"->domainMax=t.drop(1).map{it.toFloat()}
                "LUT_1D_SIZE"->error("1D LUT not supported")
                else->{require(size>0&&t.size==3&&rgb.size<size*size*size*3);t.forEach{val v=it.toFloat();require(v.isFinite());rgb.add(v)}}
            }}
            require(domainMin==listOf(0f,0f,0f)&&domainMax==listOf(1f,1f,1f)){"Nonstandard LUT domains not supported"};require(size>0&&rgb.size==size*size*size*3){"Incomplete LUT"};return Cube(size,rgb.toFloatArray())
        }
    }
}
