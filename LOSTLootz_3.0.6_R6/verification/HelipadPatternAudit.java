package net.chestloot.plugin.vehicles;

import org.bukkit.Material;

/** Pure detector regression for block-built helipad H markings. */
public final class HelipadPatternAudit {
    private static int assertions;
    private static void check(boolean condition,String message){
        assertions++;
        if(!condition)throw new AssertionError(message);
    }

    private static final class Pad {
        private final Material[][] blocks=new Material[15][15];
        Pad(){
            for(int x=0;x<15;x++)for(int z=0;z<15;z++)blocks[x][z]=Material.GRAY_CONCRETE;
        }
        Material get(int x,int z){
            int ix=x+7,iz=z+7;
            if(ix<0||ix>=15||iz<0||iz>=15)return Material.AIR;
            return blocks[ix][iz];
        }
        void h(int size){
            int half=size/2;
            for(int row=0;row<size;row++)for(int col=0;col<size;col++)
                if(col==0||col==size-1||row==half)blocks[7+col-half][7+row-half]=Material.WHITE_CONCRETE;
        }
    }

    public static void main(String[] args){
        for(int size:new int[]{3,5,7}){
            Pad pad=new Pad();pad.h(size);
            check(VehicleWreckSpawner.markedHelipadAt(pad::get,0,0),"H pad size "+size+" should be detected");
        }
        Pad missingCrossbar=new Pad();
        for(int i=-2;i<=2;i++){
            missingCrossbar.blocks[7-2][7+i]=Material.WHITE_CONCRETE;
            missingCrossbar.blocks[7+2][7+i]=Material.WHITE_CONCRETE;
        }
        check(!VehicleWreckSpawner.markedHelipadAt(missingCrossbar::get,0,0),"two isolated rails without crossbar must be rejected");

        Pad singleLine=new Pad();
        for(int i=-3;i<=3;i++)singleLine.blocks[7+i][7]=Material.WHITE_CONCRETE;
        check(!VehicleWreckSpawner.markedHelipadAt(singleLine::get,0,0),"single line must not qualify as a helipad");

        Pad carBay=new Pad();
        for(int x=0;x<4;x++){
            carBay.blocks[7+x][7-2]=Material.WHITE_CONCRETE;
            carBay.blocks[7+x][7+2]=Material.WHITE_CONCRETE;
        }
        check(!VehicleWreckSpawner.markedHelipadAt(carBay::get,0,0),"ordinary double parking stripes must not qualify as a helipad");

        Pad brokenH=new Pad();brokenH.h(5);brokenH.blocks[7][7]=Material.GRAY_CONCRETE;
        check(!VehicleWreckSpawner.markedHelipadAt(brokenH::get,0,0),"a broken H must be rejected");

        Pad alternateColor=new Pad();alternateColor.h(5);
        for(int x=0;x<15;x++)for(int z=0;z<15;z++)
            if(alternateColor.blocks[x][z]==Material.WHITE_CONCRETE)alternateColor.blocks[x][z]=Material.YELLOW_TERRACOTTA;
        check(VehicleWreckSpawner.markedHelipadAt(alternateColor::get,0,0),"yellow H markings should be accepted");

        System.out.println("HelipadPatternAudit PASS: "+assertions+" assertions (3x3/5x5/7x7 H, missing crossbar, single line, car stripes, broken H, yellow markings)");
    }
}
