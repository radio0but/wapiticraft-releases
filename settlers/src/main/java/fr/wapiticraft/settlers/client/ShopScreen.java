package fr.wapiticraft.settlers.client;

import fr.wapiticraft.settlers.ShopCategory;
import fr.wapiticraft.settlers.ShopNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

public final class ShopScreen extends Screen {
    private final ShopNetwork.View data;
    private ShopCategory category;
    private EditBox name;
    private Button save, area;
    private int x,y,w;

    static Component key(String suffix) { return Component.translatable(ShopNetwork.KEY+suffix); }

    private ShopScreen(ShopNetwork.View data) {
        super(key("title")); this.data=data; category=ShopCategory.parse(data.category());
    }

    public static void open(ShopNetwork.View data) {
        ShopPreview.clear();
        Minecraft.getInstance().setScreen(new ShopScreen(data));
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override protected void init() {
        w=Math.min(width-10,248); x=(width-w)/2; y=Math.max(4,(height-132)/2);
        String contents=name==null ? data.name() : name.getValue();
        name=new EditBox(font,x+12,y+38,w-24,19,key("name"));
        name.setMaxLength(36);
        name.setValue(contents);
        addRenderableWidget(name);
        addRenderableWidget(Button.builder(key("category."+category.key()), b -> {
            var values=ShopCategory.values();
            do{category=values[(category.ordinal()+1)%values.length];}while(!category.enabled());
            b.setMessage(key("category."+category.key()));
        }).bounds(x+12,y+62,w-24,19).build());
        save=addRenderableWidget(Button.builder(key("save"),b -> submit(ShopNetwork.SAVE)).bounds(x+12,y+88,w-24,18).build());
        area=addRenderableWidget(Button.builder(key("define_zone"),b -> submit(ShopNetwork.START)).bounds(x+12,y+109,w-24,18).build());
        name.setResponder(s -> buttons());
        buttons();
        setInitialFocus(name);
    }

    private void buttons() { save.active=area.active=!name.getValue().isBlank(); }

    private void submit(int action) {
        if (name.getValue().isBlank()) return;
        PacketDistributor.sendToServer(new ShopNetwork.Update(data.pos(),name.getValue(),category.key(),action,0));
        onClose();
    }

    @Override public void renderBackground(GuiGraphics gfx,int mouseX,int mouseY,float partial) {
        super.renderBackground(gfx,mouseX,mouseY,partial);
        panel(gfx,x,y,w,134);
        gfx.drawString(font,title,x+12,y+8,0xfff3d5ad,false);
        gfx.drawString(font,key(!data.status().isEmpty() ? data.status() : data.ready() ? "ready" : "not_ready"),
            x+12,y+21,data.status().isEmpty() ? 0xffb4c997 : 0xffff9970,false);
    }

    static void panel(GuiGraphics gfx,int x,int y,int w,int h) {
        gfx.fill(x,y,x+w,y+h,0xff282120);
        gfx.fill(x,y,x+w,y+2,0xffc99354);
    }
}
