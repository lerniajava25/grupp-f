/**
 * Email verification with a six-digit code (docs/security.md): send a code to an address, then
 * confirm it. Reusable: cases use it before a guest's case is submitted, and login is to use it for
 * its email codes instead of building its own. Knows nothing of cases or users; it only answers
 * whether a code for an address is right.
 */
package se.kommunfix.verification;
