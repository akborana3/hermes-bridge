NODE_ID_FIELD: the describe_node action takes a param named node_id (a string
identifier from an observe snapshot node entry). The wait action takes text,
cls, timeoutMs. find_nodes takes text, cls, clickable. describe_node returns
detailed properties (text, desc, cls, clickable, focusable, editable, bounds,
id) for the node matching node_id, or an error if not found.
