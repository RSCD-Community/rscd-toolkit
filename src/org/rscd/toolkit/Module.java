package org.rscd.toolkit;

import javax.swing.JComponent;
import org.rscd.toolkit.project.ServerProject;

/*
 * One editor tab. A module receives the open project when it is created and
 * owns everything inside its component; the shell only asks for a title and
 * whether there are unsaved edits before letting the window close.
 */
public interface Module {

   /** Tab title. */
   String name();

   /** Build (once) and return the module's UI. */
   JComponent ui(ServerProject project);

   /** True if this module holds edits the user has not saved. */
   boolean dirty();
}
