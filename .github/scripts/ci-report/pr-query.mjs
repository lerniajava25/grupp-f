// GraphQL query for a pull request's merge state and review threads (used by main.mjs).
// A module constant (not a file read at runtime), so no file data flows into the API request.
export const PR_QUERY = `
query ($owner: String!, $name: String!, $number: Int!) {
  repository(owner: $owner, name: $name) {
    pullRequest(number: $number) {
      number
      isDraft
      mergeable
      mergeStateStatus
      baseRefName
      headRefName
      headRefOid
      reviewThreads(first: 100) {
        nodes {
          isResolved
          isOutdated
          path
          line
          originalLine
          comments(first: 1) {
            nodes {
              author {
                login
              }
              body
              url
            }
          }
        }
      }
    }
  }
}
`;
