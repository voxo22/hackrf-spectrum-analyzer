package jspectrumanalyzer.iq;

/** Checks sparse extraction, cyclic Q delay and preserved rotation across symbol boundaries. */
public final class Dvbt2PlpConstellationTest {
	public static void main(String[] args) {
		for(int modulation=0;modulation<4;modulation++)for(boolean rotated:new boolean[]{false,true})check(modulation,rotated);
		System.out.println("PLP constellation extraction passed for all four modulations");
	}
	private static void check(int modulation,boolean rotated) {
		int blocks=5,tiBlocks=3,start=17,blockSize=16200/(2*(modulation+1));
		int[] map=new Dvbt2CellInterleaver(true,modulation).inverseMap(blocks,tiBlocks);
		float[] re=new float[start+map.length],im=new float[re.length];
		double[] angles={29.0,16.8,8.6,3.576334375};double angle=rotated?Math.toRadians(angles[modulation]):0,cos=Math.cos(angle),sin=Math.sin(angle);
		for(int i=0;i<blockSize;i++) { double x=(i%13-6)/7.0,y=(i%17-8)/9.0;
			re[start+map[i]]=(float)(x*cos-y*sin);im[start+map[rotated?(i+1)%blockSize:i]]=(float)(x*sin+y*cos);
		}
		Dvbt2PlpConstellation.Plan plan=new Dvbt2PlpConstellation.Plan(true,modulation,rotated,blocks,tiBlocks,start);
		Dvbt2PlpConstellation plot=new Dvbt2PlpConstellation(plan),second=new Dvbt2PlpConstellation(plan);
		if(plot.points().length!=0)throw new AssertionError("incomplete block should be empty");
		for(int offset=0;offset<re.length;offset+=997){int end=Math.min(re.length,offset+997);plot.accept(offset,java.util.Arrays.copyOfRange(re,offset,end),java.util.Arrays.copyOfRange(im,offset,end));}
		float[] points=plot.points();int count=Math.min(3000,blockSize),stride=Math.max(1,blockSize/count);
		if(points.length!=2*count)throw new AssertionError("missing points");
		if(second.points().length!=0)throw new AssertionError("cached plan shares frame state");
		second.accept(0,re,im);
		if(!java.util.Arrays.equals(points,second.points()))throw new AssertionError("cached plan changed output");
		for(int i=0;i<count;i++){int source=i*stride;double x=(source%13-6)/7.0,y=(source%17-8)/9.0;
			if(Math.abs(points[2*i]-(x*cos-y*sin))>1e-6||Math.abs(points[2*i+1]-(x*sin+y*cos))>1e-6)throw new AssertionError("wrong point at "+i+" modulation="+modulation+" rotated="+rotated);
		}
	}
}
