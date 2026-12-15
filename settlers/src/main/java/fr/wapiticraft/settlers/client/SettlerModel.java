package fr.wapiticraft.settlers.client;

import fr.wapiticraft.settlers.Resident;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;

final class SettlerModel extends PlayerModel<Resident> {
    SettlerModel(ModelPart root,boolean slim){super(root,slim);}

    @Override public void setupAnim(Resident r,float swing,float amount,float age,float yaw,float pitch){
        boolean seat=r.venueChair()!=null;
        boolean previous=riding;
        if(seat)riding=true;
        try {super.setupAnim(r,swing,seat?0:amount,age,yaw,pitch);}
        finally {riding=previous;}
        if(seat){
            rightLeg.xRot=leftLeg.xRot=-1.47F;
            rightLeg.yRot=.09F;
            leftLeg.yRot=-.09F;
            rightLeg.zRot=leftLeg.zRot=0;
            rightPants.copyFrom(rightLeg);
            leftPants.copyFrom(leftLeg);
        }else if(r.isApplauding()){
            float inward=.34F+.20F*Mth.cos((age+r.getId()*3F)*Mth.TWO_PI/9F);
            rightArm.xRot=leftArm.xRot=-1.38F;
            rightArm.yRot=-inward;
            leftArm.yRot=inward;
            rightArm.zRot=leftArm.zRot=0;
            rightSleeve.copyFrom(rightArm);
            leftSleeve.copyFrom(leftArm);
        }
    }
}
