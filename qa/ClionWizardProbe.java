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
 * No product API calls, hidden license flags or account manipulation. Only explicitly approved v2.0 agreement and negative telemetry selection. */
public class ClionWizardProbe {
    static Path out, project;
    static Robot robot;
    static boolean agreementAccepted=false, telemetryDeclined=false;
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
    // Normalize only presentation differences in this one known negative action.
    static String normalizedLabel(String value){
        return Objects.toString(value,"")
            .replaceAll("(?is)<[^>]*>", "")
            .replaceAll("(?i)&(?:apos|rsquo|#39|#x27|#8217|#x2019);", "'")
            .replace('\u2019', '\'').replace('\u2018', '\'')
            .replace('\u00a0', ' ')
            .replaceAll("(?i)&nbsp;", " ")
            .replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
    }
    static boolean declineTelemetryLabel(String raw, String accessible){
        String r=normalizedLabel(raw), a=normalizedLabel(accessible);
        // Exact complete label only; never substring, never positive consent.
        // Require consistency when both Swing sources describe a recognizable action.
        return r.equals("don't send") && (a.isEmpty()||a.equals("don't send"))
            || a.equals("don't send") && r.isEmpty();
    }
    public static void main(String[] args){
        String[] yes={"Don't Send","Don’t Send","<html>Don&rsquo;t Send</html>",
            "<html><b>Don&#39;t</b>&nbsp;Send</html>", "  Don&#x2019;t  Send  "};
        for(String x:yes)if(!declineTelemetryLabel(x,"Don't Send"))
            throw new AssertionError("negative label rejected: "+x);
        if(!declineTelemetryLabel(null,"Don’t Send"))throw new AssertionError("accessible-only label rejected");
        String[] no={"Send Anonymous Statistics","Don't Send Statistics","Don't Send / Continue",
            "Please Don't Send","Don't Send?","No Thanks","Do Not Send",""};
        for(String x:no)if(declineTelemetryLabel(x,""))throw new AssertionError("unexpected match: "+x);
        if(declineTelemetryLabel("Send Anonymous Statistics","Don't Send")
            ||declineTelemetryLabel("Don't Send","Send Anonymous Statistics"))
            throw new AssertionError("conflicting accessible/raw labels accepted");
        System.out.println("Exact negative telemetry label checks passed");
    }
    static boolean firstRunAuthorized()throws Exception{
        // Only the exact previously observed agreement, with explicit owner consent.
        // No license/trial/account actions, no other agreements.
        Object[] action=edt(()->{
            for(Window w:Window.getWindows())if(w.isShowing()&&w instanceof Dialog){
                java.util.List<Component> a=new ArrayList<>();walk(w,a);
                if(title(w).equals("CLion User Agreement")&&!agreementAccepted){
                    boolean version=false; JCheckBox cb=null; JButton next=null;
                    for(Component c:a){
                        if(c instanceof JTextComponent t && t.getText().contains("JETBRAINS USER AGREEMENT")&&t.getText().contains("Version 2.0, effective as of April 10, 2025"))version=true;
                        if(c instanceof JCheckBox b && Objects.toString(b.getText(),"").contains("I confirm that I have read and accept the terms of this User Agreement"))cb=b;
                        if(c instanceof JButton b && Objects.toString(b.getText(),"").equals("Continue"))next=b;
                    }
                    if(version&&cb!=null&&next!=null)return new Object[]{"agreement",center(cb),center(next),cb.isSelected()};
                }
                if(title(w).equalsIgnoreCase("Data Sharing")&&!telemetryDeclined){
                    for(Component c:a)if(c instanceof JButton b && b.isEnabled()
                        &&declineTelemetryLabel(b.getText(),b.getAccessibleContext()==null?null:b.getAccessibleContext().getAccessibleName()))
                        return new Object[]{"telemetry",center(c)};
                }
            }
            return null;
        });
        if(action==null)return false;
        if(action[0].equals("agreement")){
            snap("approved-agreement-before");
            if(!(Boolean)action[3])rawClick((Point)action[1]);
            rawClick((Point)action[2]);agreementAccepted=true;
            write("Explicitly owner-approved standard CLion User Agreement v2.0 (April 10, 2025) clicked via visible controls only.");
        }else{
            snap("declined-telemetry-before");
            rawClick((Point)action[1]);telemetryDeclined=true;write("Optional telemetry declined using visible negative button.");
        }
        Thread.sleep(2500);
        return true;
    }
    static void rawClick(Point p)throws Exception{
        if(p==null)throw new IllegalStateException("Missing visible UI location");
        robot.mouseMove(p.x,p.y); robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);Thread.sleep(450);
    }
    static void guard()throws Exception{
        // Agreement may transition directly to Data Sharing; inspect that new
        // visible modal before the general safety boundary. Bounded only.
        for(int i=0;i<2;i++)if(!firstRunAuthorized())break;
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
        if(b.startsWith("Data Sharing;")&&!telemetryDeclined&&firstRunAuthorized()){
            guard();
            return;
        }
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
    static Point listRow(String wanted, String dialogTitle)throws Exception{
        return edt(()->{
            for(Window w:Window.getWindows())if(w.isShowing()&&(dialogTitle==null||title(w).equals(dialogTitle))){
                java.util.List<Component> a=new ArrayList<>();walk(w,a);
                for(Component c:a)if(c instanceof JList<?> l)for(int i=0;i<l.getModel().getSize();i++){
                    String label=Objects.toString(l.getModel().getElementAt(i)).trim();
                    if(!label.equalsIgnoreCase(wanted))continue;
                    Rectangle r=l.getCellBounds(i,i);if(r!=null&&l.getVisibleRect().intersects(r)){
                        Point pos=l.getLocationOnScreen();return new Point(pos.x+r.x+r.width/2,pos.y+r.y+r.height/2);
                    }
                }
            }return null;
        });
    }
    static Point dialogButton(String wanted,String dialogTitle)throws Exception{
        return edt(()->{
            for(Window w:Window.getWindows())if(w.isShowing()&&title(w).equals(dialogTitle)){
                java.util.List<Component> a=new ArrayList<>();walk(w,a);
                for(Component c:a)if(c.isEnabled()&&(text(c).equalsIgnoreCase(wanted)||text(c).equalsIgnoreCase(wanted+" "+wanted)))return center(c);
            }return null;
        });
    }
    static boolean visualStudioFirst()throws Exception{
        return edt(()->{
            for(Window w:Window.getWindows())if(w.isShowing()&&title(w).equals("Open Project Wizard")){
                java.util.List<Component> a=new ArrayList<>();walk(w,a);
                for(Component c:a)if(c instanceof JList<?> l&&l.getModel().getSize()>0&&Objects.toString(l.getModel().getElementAt(0)).trim().equals("Visual Studio"))return true;
            }return false;
        });
    }
    static void chooseVisualStudio()throws Exception{
        Point vs=waitFor(()->listRow("Visual Studio","Open Project Wizard"),80);
        if(vs==null)throw new IllegalStateException("Supported Visual Studio toolchain not detected in real CLion toolchain wizard");
        click(vs);
        if(!visualStudioFirst()){
            Point up=dialogButton("Up","Open Project Wizard");
            if(up==null)throw new IllegalStateException("Cannot make Visual Studio default in visible toolchain wizard");
            click(up);
        }
        if(!visualStudioFirst())throw new IllegalStateException("Visual Studio is not first/default in the observed toolchain list");
        dump("05-visual-studio-toolchain");
        Point ok=waitFor(()->dialogButton("OK","Open Project Wizard"),45);
        if(ok==null)throw new IllegalStateException("Visible toolchain dialog OK not available");
        click(ok);
    }
    static boolean selectPrebuilt(boolean expected)throws Exception{
        Object[] state=edt(()->{
            for(Component c:components())if(c instanceof JCheckBox b&&Objects.toString(b.getText(),"").equals("Use bundled prebuilt SDK (faster, supported architecture/toolchain only)"))
                return new Object[]{center(b),b.isSelected()};return null;
        });
        if(state==null)return false;
        if((Boolean)state[1]!=expected)click((Point)state[0]);
        return edt(()->{
            for(Component c:components())if(c instanceof JCheckBox b&&Objects.toString(b.getText(),"").equals("Use bundled prebuilt SDK (faster, supported architecture/toolchain only)"))return b.isSelected()==expected;
            return false;
        });
    }
    static boolean hasCompilerCache()throws Exception{
        if(!Files.exists(project.resolve("CMakeLists.txt")))return false;
        try(var paths=Files.walk(project,8)){
            for(Path p:paths.filter(x->x.getFileName().toString().equals("CMakeCXXCompiler.cmake")).toList()){
                String data=Files.readString(p);
                if(data.contains("CMAKE_CXX_COMPILER_ID \"MSVC\""))return true;
            }
        }return false;
    }
    static boolean executableExists()throws Exception{
        try(var paths=Files.walk(project,8)){
            return paths.anyMatch(p->p.getFileName().toString().equalsIgnoreCase("ege-demo.exe")&&Files.isRegularFile(p));
        }
    }
    static void closeProject()throws Exception{
        key(KeyEvent.VK_A,KeyEvent.VK_CONTROL,KeyEvent.VK_SHIFT);
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection("Close Project"),null);
        key(KeyEvent.VK_V,KeyEvent.VK_CONTROL);
        Point action=waitFor(()->{
            Point p=listRow("Close Project",null);
            return p!=null?p:button("Close Project");
        },15);
        if(action==null){dump("close-project-action-not-found");throw new IllegalStateException("Could not locate exact Close Project IDE action");}
        click(action);
        // A result may dispatch on click; only press Enter if the same
        // exact action remains visible, never on a different window.
        Thread.sleep(800);
        if(listRow("Close Project",null)!=null||button("Close Project")!=null)key(KeyEvent.VK_ENTER);
    }
    static void verifyMode(boolean prebuilt)throws Exception{
        Path ege=project.resolve("ege");
        if(prebuilt){
            if(!Files.readString(ege.resolve("sdk.properties")).contains("sdk.commit=eb716456155bfa50f9b745e9fbd714e50e39bd3e")
                ||!Files.readString(ege.resolve("source-commit.txt")).strip().equals("a65315017ea7b5794a4634aef0583992356042e7")
                ||!Files.isRegularFile(ege.resolve("lib/msvc/x64/graphics.lib"))||Files.exists(ege.resolve("src/graphics.cpp")))
                throw new IllegalStateException("Generated prebuilt mode provenance does not match final canonical SDK");
        }else{
            if(!Files.readString(ege.resolve("source.properties")).contains("ege.commit=a65315017ea7b5794a4634aef0583992356042e7")
                ||!Files.isRegularFile(ege.resolve("src/graphics.cpp"))||Files.exists(ege.resolve("sdk.properties")))
                throw new IllegalStateException("Generated source provenance/mode does not match final core");
        }
        write("Exact generated native resource mode and provenance verified.");
    }
    static void runMode(Path allOut,Path projects,boolean prebuilt)throws Exception{
        String mode=prebuilt?"prebuilt":"source";
        out=allOut.resolve(mode);project=projects.resolve("xege GUI 测试 "+mode);Files.createDirectories(out);
        Point entry=waitFor(()->button("New Project"),100);
        dump("01-welcome");
        if(entry==null)throw new IllegalStateException("Visible New Project action not found");
        click(entry);Thread.sleep(1500);dump("02-wizard");
        Point ege=waitFor(ClionWizardProbe::egeRow,30);
        if(ege==null)throw new IllegalStateException("Xege (EGE) provider not visible");
        click(ege);Thread.sleep(700);dump("03-xege-selected");
        if(!selectPrebuilt(prebuilt))throw new IllegalStateException("Could not verify actual prebuilt/source checkbox selection");
        Point loc=waitFor(ClionWizardProbe::locationField,15);
        if(loc==null)throw new IllegalStateException("Project Location field not identified");
        click(loc);key(KeyEvent.VK_A,KeyEvent.VK_CONTROL);
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(project.toString()),null);
        key(KeyEvent.VK_V,KeyEvent.VK_CONTROL);dump("04-project-location");
        Point create=waitFor(()->button("Create"),30);
        if(create==null)throw new IllegalStateException("Enabled Create button not found");
        click(create);
        // First clean profile's bundled MinGW is not the pinned SDK GCC 13.1.
        // Select the actual supported installed Visual Studio toolchain by its visible UI.
        if(prebuilt)chooseVisualStudio();
        long until=System.nanoTime()+120_000_000_000L;
        boolean cmake=false;
        while(System.nanoTime()<until){
            guard();if(hasCompilerCache()){cmake=true;break;}Thread.sleep(1500);
        }
        dump("06-cmake");
        if(!cmake)throw new IllegalStateException("No automatically linked MSVC CMake compiler cache; do not force mismatched SDK");
        verifyMode(prebuilt);
        Point run=waitFor(()->button("Run 'ege-demo'"),60);
        if(run==null)throw new IllegalStateException("Actual IDE Run ege-demo action unavailable");
        click(run);
        long runUntil=System.nanoTime()+(prebuilt?180L:330L)*1_000_000_000L;
        boolean built=false;
        while(System.nanoTime()<runUntil){
            guard();if(executableExists()){built=true;break;}Thread.sleep(1500);
        }
        dump("07-run");
        if(!built)throw new IllegalStateException("IDE Run did not generate ege-demo.exe before mode-specific timeout");
        Files.writeString(out.resolve("ui-result.txt"),"BUILD_RUN_REQUESTED");
        write("Actual wizard and MSVC configure accepted; waiting independent owned native HWND/exit.");
        long exitDeadline=System.nanoTime()+60_000_000_000L;
        while(System.nanoTime()<exitDeadline&&!Files.exists(out.resolve("native-closed.ok")))Thread.sleep(500);
        if(!Files.exists(out.resolve("native-closed.ok")))throw new IllegalStateException("Native HWND exit not confirmed");
        if(prebuilt)closeProject();
    }
    static void drive(){
        Path allOut=null;
        try{
            allOut=Path.of(System.getProperty("xege.qa.out"));
            Path projects=Path.of(System.getProperty("xege.qa.project"));
            out=allOut.resolve("prebuilt");Files.createDirectories(out);
            Thread.sleep(7000);robot=new Robot();robot.setAutoDelay(40);
            runMode(allOut,projects,true);
            runMode(allOut,projects,false);
            Files.writeString(allOut.resolve("overall-result.txt"),"BOTH_MODES_COMPLETE");
        }catch(Throwable e){
            try{write(e.getClass().getName()+" "+e.getMessage());dump("blocked");}catch(Exception ignored){}
            try{if(out!=null)Files.writeString(out.resolve("ui-result.txt"),"BLOCKED");if(allOut!=null)Files.writeString(allOut.resolve("overall-result.txt"),"BLOCKED");}catch(Exception ignored){}
        }
    }
}
