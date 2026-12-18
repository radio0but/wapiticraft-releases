package fr.wapiticraft.settlers.domain;

/** Center the biggest supported square inside the user-selected rectangle. */
public record YuleFootprint(int minX, int minZ, int width){
    public static final int MIN=3, MAX=15;
    public static YuleFootprint between(int x1,int z1,int x2,int z2){
        int x=Math.min(x1,x2),z=Math.min(z1,z2),dx=Math.abs(x2-x1)+1,dz=Math.abs(z2-z1)+1;
        int n=Math.min(MAX,Math.min(dx,dz));
        return new YuleFootprint(x+(dx-n)/2,z+(dz-n)/2,n);
    }
    public int centerX(){return minX+(width-1)/2;}
    public int centerZ(){return minZ+(width-1)/2;}
    public int height(){return 4+width*5/4;}
}
