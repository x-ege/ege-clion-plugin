import java.awt.*;
import java.awt.event.*;
import java.awt.datatransfer.StringSelection;
import java.awt.image.BufferedImage;
import java.io.*;
import java.lang.instrument.Instrumentation;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.regex.Pattern;
import javax.accessibility.*;
import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.text.JTextComponent;

/** Disposable-runner testing only: observe Swing UI, then use real mouse/key input.
 * No product API calls, hidden license flags, account manipulation or consent clicks. */
public class ClionWizardProbe {
    static Path out, project;
    static Robot robot;
    static final Pattern boundary=Pattern.compile("(?i)license activation|licen[cs]es|user agreement|privacy policy|jetbrains account|data sharing|start.*trial|activate.*license");
    public static void premain(String ignored, Instrumentation inst) {
        Thread t=new Thread(ClionWizardProbe::drive,"disposable-wizard-qa");
        t.setDaemon(true);t.start();
    }
    static void write(String s){
        try { Files.writeString(out.resolve("ui-probe.log"),s+"\n",StandardCharsets.UTF_8,StandardOpenOption.CREATE,StandardOpenOption.APPEND); }
        catch(Exception ignored){}
    }
    static <T>T edt(Callable<T> c)throws Exception{
        FutureTask<T> f=new FutureTask<>(c);EventQueue.invokeLater(f);
        return f.get(20,java.util.concurrent.TimeUnit.SECONDS);
    }
    static String text(Component c){
        String t="";
        if(c instanceof AbstractButton b) t=Objects.toString(b.getText(),"");
        else if(c instanceof JLabel l)t=Objects.toString(l.getText(),"");
        else if(c instanceof JTextComponent fld)t=Objects.toString(fld.getText(),"");
        AccessibleContext a=c.getAccessibleContext();
        if(a!=null && a.getAccessibleName()!=null)t+=" "+a.getAccessibleName();
        return t.replaceAll("<[^>]+>","").trim();
    }
    static void walk(Component c,java.util.List<Component> l){
        if(!c.isShowing())return;l.add(c);
        if(c instanceof Container ct)for(Component b:ct.getComponents())walk(b,l);
    }
    static java.util.List<Component> components(){
        java.util.List<Component> a=new ArrayList<>();
        for(Window w:Window.getWindows())if(w.isShowing())walk(w,a);
        return a;
    }
    static String title(Window w){
        if(w instanceof Frame f)return Objects.toString(f.getTitle(),"");
        if(w instanceof Dialog d)return Objects.toString(d.getTitle(),"");
        return "";
    }
    static void guard()throws Exception{
        String b=edt(()->{
            StringBuilder r=new StringBuilder();
            for(Window w:Window.getWindows())if(w.isShowing()&&boundary.matcher(title(w)).find())r.append(title(w)).append(';');
            // Check actual modal dialog text only, not citations to docs inside project/tool panes.
            for(Window w:Window.getWindows())if(w instanceof Dialog d&&d.isShowing()&&d.isModal()){
                java.util.List<Component> a=new ArrayList<>();walk(d,a);
                for(Component c:a){String x=text(c);if(boundary.matcher(x).find())r.append(x).append(';');}
            }
            return r.toString();
        });
        if(!b.isEmpty())throw new IllegalStateException("BOUNDARY: explicit sign-in/license/consent prompt; no interaction "+b);
    }
    static Point center(Component c) {
        try {Point p=c.getLocationOnScreen();return new Point(p.x+c.getWidth()/2,p.y+c.getHeight()/2);}
        catch(Exception e){return null;}
    }
    static void click(Point p)throws Exception{
        if(p==null)throw new IllegalStateException("No real visible UI position");
        guard();robot.mouseMove(p.x,p.y);robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);Thread.sleep(450);
    }
    static void key(int k,int...mods)throws Exception{
        guard();for(int m:mods)robot.keyPress(m);robot.keyPress(k);robot.keyRelease(k);for(int i=mods.length-1;i>=0;i--)robot.keyRelease(mods[i]);
        Thread.sleep(350);
    }
    static void snap(String name)throws Exception{
        BufferedImage x=robot.createScreenCapture(new Rectangle(Toolkit.getDefaultToolkit().getScreenSize()));
        ImageIO.write(x,"png",out.resolve(name+".png").toFile());
    }
    static void dump(String name)throws Exception{
        String state=edt(()->{
            StringBuilder b=new StringBuilder();
            for(Window w:Window.getWindows())if(w.isShowing())b.append("WINDOW ").append(w.getClass().getName()).append(" ").append(title(w)).append("\n");
            for(Component c:components()){
                String t=text(c);
                if(!t.isBlank())b.append(c.getClass().getName()).append(" ").append(center(c)).append(" ").append(t.length()>180?t.substring(0,180):t).append("\n");
                if(c instanceof JList<?> l){
                    for(int i=0;i<Math.min(30,l.getModel().getSize());i++)b.append("LIST ").append(i).append(" ").append(l.getModel().getElementAt(i)).append("\n");
                }
                if(c instanceof JTree t2)for(int i=0;i<Math.min(30,t2.getRowCount());i++)b.append("TREE ").append(i).append(" ").append(t2.getPathForRow(i)).append("\n");
            }
            return b.toString();
        });
        Files.writeString(out.resolve(name+".txt"),state);snap(name);
    }
    static Point button(String name)throws Exception{
        return edt(()->{
            for(Component c:components()){
                String t=text(c);
                if((t.equalsIgnoreCase(name)||t.equalsIgnoreCase(name+" "+name))&&c.isEnabled()&&c.getWidth()>4&&c.getHeight()>4) return center(c);
            }
            return null;
        });
    }
    static Point egeRow()throws Exception{
        return edt(()->{
            for(Component c:components()){
                if(c instanceof JList<?> l){
                    for(int i=0;i<l.getModel().getSize();i++){
                        String t=Objects.toString(l.getModel().getElementAt(i));
                        if(t.toLowerCase(Locale.ROOT).contains("xege")||t.contains("Xege (EGE)")){
                            Rectangle r=l.getCellBounds(i,i);if(r!=null&&l.getVisibleRect().intersects(r)){
                                Point p=l.getLocationOnScreen();return new Point(p.x+r.x+r.width/2,p.y+r.y+r.height/2);
                            }
                        }
                    }
                } else if(c instanceof JTree tree){
                    for(int i=0;i<tree.getRowCount();i++){
                        var path=tree.getPathForRow(i);
                        if(path!=null&&Objects.toString(path.getLastPathComponent()).toLowerCase(Locale.ROOT).contains("xege")){
                            Rectangle r=tree.getRowBounds(i);if(r!=null&&tree.getVisibleRect().intersects(r)){
                                Point p=tree.getLocationOnScreen();return new Point(p.x+r.x+r.width/2,p.y+r.y+r.height/2);
                            }
                        }
                    }
                } else if(text(c).equalsIgnoreCase("Xege (EGE)"))return center(c);
            }
            return null;
        });
    }
    static Point locationField()throws Exception{
        return edt(()->{
            for(Component c:components())if(c instanceof JTextComponent f&&f.isEditable()&&f.isEnabled()){
                String t=Objects.toString(f.getText(),"").toLowerCase(Locale.ROOT);
                if(t.contains("clionprojects")||t.contains("untitled")||t.matches("^[a-z]:[\\\\/].*")||t.startsWith("~"))return center(f);
            }
            return null;
        });
    }
    static Point waitFor(Callable<Point> find,int max)throws Exception{
        long deadline=System.nanoTime()+max*1_000_000_000L;
        do{guard();Point p=find.call();if(p!=null)return p;Thread.sleep(1000);}while(System.nanoTime()<deadline);
        return null;
    }
    static void drive(){
        String mode="BLOCKED";
        try{
            out=Path.of(System.getProperty("xege.qa.out"));
            project=Path.of(System.getProperty("xege.qa.project"));
            Files.createDirectories(out);
            Thread.sleep(7000);robot=new Robot();robot.setAutoDelay(40);
            Point entry=waitFor(()->button("New Project"),100);
            dump("01-welcome");
            if(entry==null)throw new IllegalStateException("Visible New Project action not found");
            click(entry);
            Thread.sleep(1500);dump("02-wizard");
            Point ege=waitFor(ClionWizardProbe::egeRow,30);
            if(ege==null)throw new IllegalStateException("Xege (EGE) provider not visible");
            click(ege);Thread.sleep(700);dump("03-xege-selected");
            Point loc=waitFor(ClionWizardProbe::locationField,15);
            if(loc==null)throw new IllegalStateException("Project Location field not identified");
            click(loc);key(KeyEvent.VK_A,KeyEvent.VK_CONTROL);
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(project.toString()),null);
            key(KeyEvent.VK_V,KeyEvent.VK_CONTROL);
            dump("04-project-location");
            Point create=waitFor(()->button("Create"),30);
            if(create==null)throw new IllegalStateException("Enabled Create button not found");
            click(create);
            long until=System.nanoTime()+120_000_000_000L;
            boolean cmake=false;while(System.nanoTime()<until){
                guard();
                if(Files.exists(project.resolve("CMakeLists.txt"))){
                    try(var paths=Files.walk(project,5)){if(paths.anyMatch(p->p.getFileName().toString().equals("CMakeCache.txt"))){cmake=true;break;}}
                }Thread.sleep(1500);
            }
            dump("05-cmake");
            if(!cmake)throw new IllegalStateException("No automatically linked CMake cache");
            // Wait a bounded interval for model/indexing, invoke standard IDE Run.
            Thread.sleep(5000);key(KeyEvent.VK_F10,KeyEvent.VK_SHIFT);
            Thread.sleep(30000);
            dump("06-run");
            try(var paths=Files.walk(project,7)){
                if(!paths.anyMatch(p->p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".exe")&&p.getFileName().toString().toLowerCase(Locale.ROOT).contains("ege-demo")))
                    throw new IllegalStateException("No generated ege-demo.exe from IDE Run");
            }
            // PS host independently requires actual owned native EGE HWND and exit.
            mode="BUILD_RUN_REQUESTED";write("UI accepted new project and auto CMake cache; actual native HWND must be independently verified.");
        }catch(Throwable e){
            try{write(e.getClass().getName()+" "+e.getMessage());dump("blocked");}catch(Exception ignored){}
        }finally{
            try{Files.writeString(out.resolve("ui-result.txt"),mode);}catch(Exception ignored){}
        }
    }
}
