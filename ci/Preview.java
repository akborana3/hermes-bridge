// Compact CI inspection image of the synthetic emulator only. No build artifact is retained.
import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.Base64;
import java.io.*;
class Preview {
  public static void main(String[] args) throws Exception {
    if (!"true".equals(System.getenv("GITHUB_ACTIONS"))) return;
    BufferedImage input=ImageIO.read(System.in);
    int w=540,h=w*input.getHeight()/input.getWidth();
    BufferedImage thumb=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
    Graphics2D g=thumb.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
    g.drawImage(input,0,0,w,h,null);
    g.dispose();
    ByteArrayOutputStream out=new ByteArrayOutputStream();
    ImageIO.write(thumb,"jpg",out);
    String s=Base64.getEncoder().encodeToString(out.toByteArray());
    for(int i=0;i<s.length();i+=2400) System.out.println("SAMPLE_"+args[0]+" "+s.substring(i,Math.min(i+2400,s.length())));
  }
}
