package fr.wapiticraft.settlers.client;

import fr.wapiticraft.settlers.Resident;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;

final class SettlerModel extends PlayerModel<Resident> {
    private boolean previouslyBent;
    SettlerModel(ModelPart root,boolean slim){super(root,slim);}

    @Override public void setupAnim(Resident r,float swing,float amount,float age,float yaw,float pitch){
        // A model instance renders multiple residents. Reset the offsets left by the previous stoop.
        if(previouslyBent){body.resetPose();head.resetPose();rightArm.resetPose();leftArm.resetPose();previouslyBent=false;}
        // Teenagers retain family behaviour, but no longer use the baby-proportioned model.
        young=r.lifeStage()==fr.wapiticraft.settlers.domain.ResidentAge.Stage.CHILD;
        boolean seat=r.createSeatPosition()!=null;
        rightArmPose=r.isUsingItem()&&r.getMainHandItem().is(net.minecraft.world.item.Items.BOW)?net.minecraft.client.model.HumanoidModel.ArmPose.BOW_AND_ARROW:net.minecraft.client.model.HumanoidModel.ArmPose.EMPTY;
        boolean previous=riding;
        if(seat)riding=true;
        try {super.setupAnim(r,swing,seat?0:amount,age,yaw,pitch);}
        finally {riding=previous;}
        body.zRot=0;head.zRot=0;hat.copyFrom(head);jacket.copyFrom(body);
        if(seat){
            rightLeg.xRot=leftLeg.xRot=-1.47F;
            rightLeg.yRot=.09F;
            leftLeg.yRot=-.09F;
            rightLeg.zRot=leftLeg.zRot=0;
            rightPants.copyFrom(rightLeg);
            leftPants.copyFrom(leftLeg);
        }
        if(r.liftsYulePiece()){
            float f=r.yuleLiftProgress(age);
            f=f*f*(3F-2F*f);
            rightArm.xRot=leftArm.xRot=Mth.lerp(f,-.68F,-2.47F);
            rightArm.yRot=-.28F;leftArm.yRot=.28F;
            rightArm.zRot=leftArm.zRot=0;
            rightSleeve.copyFrom(rightArm);leftSleeve.copyFrom(leftArm);
        }else if(r.holdsYuleParcel()){
            rightArm.xRot=leftArm.xRot=-1.08F;
            rightArm.yRot=-.24F;leftArm.yRot=.24F;
            rightArm.zRot=leftArm.zRot=0;
            rightSleeve.copyFrom(rightArm);leftSleeve.copyFrom(leftArm);
        }else if(!seat&&r.yuleGreeting()!=0){
            float t=r.yuleGreetingProgress(age),weight=Mth.sin(t*Mth.PI);
            if(r.yuleGreeting()==1){
                rightArm.xRot=weight*(-1.15F+.17F*Mth.sin(t*Mth.TWO_PI*3));
                rightArm.yRot=-.20F*weight;
            }else if(r.yuleGreeting()==2){
                head.yRot+=.33F*weight;head.xRot+=.16F*weight;hat.copyFrom(head);
                rightArm.xRot=-.64F*weight;leftArm.xRot=-.40F*weight;
            }else{
                rightArm.xRot=leftArm.xRot=-1.38F*weight;
                rightArm.yRot=-.47F*weight;leftArm.yRot=.47F*weight;
            }
            rightSleeve.copyFrom(rightArm);leftSleeve.copyFrom(leftArm);
        }else if(!seat&&r.yuleDancing()){
            float step=Mth.sin(age*.36F+r.getId());
            rightArm.xRot=-.75F+.58F*step;leftArm.xRot=-.75F-.58F*step;
            rightArm.zRot=.30F;leftArm.zRot=-.30F;
            rightLeg.xRot=.19F*step;leftLeg.xRot=-.19F*step;
            body.zRot=.1F*step;head.zRot=-.14F*step;hat.copyFrom(head);
            rightSleeve.copyFrom(rightArm);leftSleeve.copyFrom(leftArm);
            rightPants.copyFrom(rightLeg);leftPants.copyFrom(leftLeg);jacket.copyFrom(body);
        }else if(!seat&&r.isApplauding()){
            float inward=.34F+.20F*Mth.cos((age+r.getId()*3F)*Mth.TWO_PI/9F);
            rightArm.xRot=leftArm.xRot=-1.38F;
            rightArm.yRot=-inward;
            leftArm.yRot=inward;
            rightArm.zRot=leftArm.zRot=0;
            rightSleeve.copyFrom(rightArm);
            leftSleeve.copyFrom(leftArm);
        }
        if(r.hasBentBack()&&!r.isSleeping()&&!seat&&!r.isPassenger()){
            // Rotate torso around hips, not the shoulders: no gap between torso and legs.
            float bend=switch(r.bentBackSeverity()){case 1->.18F;case 2->.34F;default->.52F;};
            float forward=Mth.sin(bend),rise=1F-Mth.cos(bend);
            body.xRot+=bend;body.z-=12F*forward;body.y+=12F*rise;
            head.xRot+=bend/3F;head.z-=12F*forward;head.y+=12F*rise;
            rightArm.z-=10F*forward;leftArm.z-=10F*forward;
            rightArm.y+=10F*rise;leftArm.y+=10F*rise;
            if(ElderAidLayer.visible(r)){
                rightArm.xRot=r.bentBackSeverity()==2?-.40F:-.58F;
                rightArm.yRot=rightArm.zRot=0;
                if(r.bentBackSeverity()==3){leftArm.xRot=-.58F;leftArm.yRot=leftArm.zRot=0;}
            }
            jacket.copyFrom(body);hat.copyFrom(head);rightSleeve.copyFrom(rightArm);leftSleeve.copyFrom(leftArm);
            previouslyBent=true;
        }
    }
}
