import { createContext, useContext } from "react";
import type { Account } from "./auth";
import type { Notice } from "./claim";

/**
 * Who is logged in and where the page is. `account` is undefined while /api/me is being asked,
 * null when nobody is logged in. Outside a provider (the report form on its own, as in its tests)
 * there is no session and no menu.
 */
export type Session = {
  account: Account | null | undefined;
  path: string;
  /** Goes to a page; `notice` is a message that page shows once (gone at the next navigation). */
  navigate: (path: string, notice?: Notice) => void;
  notice: Notice | null;
  /** Asks /api/me again, e.g. after login; returns who is logged in now. */
  refresh: () => Promise<Account | null>;
  logout: () => Promise<void>;
};

export const SessionContext = createContext<Session | null>(null);

export const useSession = () => useContext(SessionContext);

/** Where an account belongs after login: /api/me decides (STAFF → Personal, CITIZEN → Mina ärenden). */
export const homeOf = (account: Account) =>
  account.role === "STAFF" ? "/personal" : "/mina-arenden";
